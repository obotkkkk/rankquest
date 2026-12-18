package com.rankquest.module;

import com.rankquest.api.RankQuestAPI;
import com.rankquest.api.event.CoreEvents;
import com.rankquest.api.event.EventBus;
import com.rankquest.api.module.ModuleDescriptor;
import com.rankquest.api.module.ModuleService;
import com.rankquest.db.DatabaseManager;
import com.rankquest.util.NameKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * So dang ky module: kiem tra dependency, giu service registry va chay lifecycle hook.
 *
 * <p>Module "rankquest-core" luon duoc coi la da dang ky.</p>
 */
public final class ModuleManager implements ModuleService {

    public static final String CORE_MODULE_ID = "rankquest-core";

    private static final org.slf4j.Logger LOGGER =
            org.slf4j.LoggerFactory.getLogger("RankQuest");

    private final DatabaseManager db;
    private final EventBus events;
    private final Map<String, ModuleDescriptor> modules = new LinkedHashMap<>();
    private final Map<String, Object> services = new ConcurrentHashMap<>();
    private volatile boolean serverReady;

    public ModuleManager(DatabaseManager db, EventBus events) {
        this.db = db;
        this.events = events;
    }

    @Override
    public synchronized boolean register(ModuleDescriptor descriptor) {
        if (descriptor == null) {
            return false;
        }
        String id = NameKey.of(descriptor.id());
        if (CORE_MODULE_ID.equals(id)) {
            LOGGER.warn("[RankQuest] module '{}' la Core, khong can dang ky lai", id);
            return false;
        }
        if (modules.containsKey(id)) {
            LOGGER.warn("[RankQuest] module '{}' da duoc dang ky, bo qua", id);
            return false;
        }
        List<String> missing = new ArrayList<>();
        for (String dependency : descriptor.requiredModules()) {
            String dep = NameKey.of(dependency);
            if (dep.isEmpty() || CORE_MODULE_ID.equals(dep) || modules.containsKey(dep)) {
                continue;
            }
            missing.add(dependency);
        }
        if (!missing.isEmpty()) {
            LOGGER.error("[RankQuest] không đăng ký được module '{}': thiếu dependency {}",
                    id, missing);
            return false;
        }
        for (String optional : descriptor.optionalModules()) {
            String dep = NameKey.of(optional);
            if (!dep.isEmpty() && !CORE_MODULE_ID.equals(dep) && !modules.containsKey(dep)) {
                LOGGER.info("[RankQuest] module '{}': optional '{}' không có mặt - bỏ qua phần mở rộng",
                        id, optional);
            }
        }
        modules.put(id, descriptor);
        persist(descriptor);
        events.post(new CoreEvents.ModuleRegisteredEvent(id, descriptor.version(),
                descriptor.apiVersion(), serverReady));
        try {
            descriptor.lifecycle().onRegistered(this);
        } catch (RuntimeException e) {
            LOGGER.error("[RankQuest] module '{}' lỗi trong onRegistered: {}", id, e.toString());
        }
        LOGGER.info("[RankQuest] module '{}' v{} đã đăng ký (api v{})",
                id, descriptor.version(), descriptor.apiVersion());
        return true;
    }

    @Override
    public synchronized boolean isRegistered(String moduleId) {
        String id = NameKey.of(moduleId);
        return CORE_MODULE_ID.equals(id) || modules.containsKey(id);
    }

    @Override
    public synchronized Optional<ModuleDescriptor> descriptor(String moduleId) {
        return Optional.ofNullable(modules.get(NameKey.of(moduleId)));
    }

    @Override
    public synchronized Collection<ModuleDescriptor> modules() {
        return List.copyOf(modules.values());
    }

    @Override
    public synchronized Collection<String> missingDependencies(String moduleId) {
        ModuleDescriptor descriptor = modules.get(NameKey.of(moduleId));
        if (descriptor == null) {
            return List.of();
        }
        List<String> missing = new ArrayList<>();
        for (String dep : descriptor.requiredModules()) {
            String key = NameKey.of(dep);
            if (!CORE_MODULE_ID.equals(key) && !modules.containsKey(key)) {
                missing.add(dep);
            }
        }
        return missing;
    }

    @Override
    public <T> void registerService(String id, Class<T> type, T instance) {
        if (id == null || id.isBlank() || type == null || instance == null) {
            throw new IllegalArgumentException("service id/type/instance không được rỗng");
        }
        if (!type.isInstance(instance)) {
            throw new IllegalArgumentException("instance không phải " + type.getName());
        }
        services.put(key(id, type), instance);
    }

    @Override
    public <T> Optional<T> service(String id, Class<T> type) {
        Object value = services.get(key(id, type));
        return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
    }

    @Override
    public <T> T requireService(String id, Class<T> type) {
        return service(id, type).orElseThrow(() -> new IllegalStateException(
                "service '" + id + "' (" + type.getSimpleName() + ") chưa được đăng ký"));
    }

    @Override
    public <T> void unregisterService(String id, Class<T> type) {
        services.remove(key(id, type));
    }

    @Override
    public synchronized void fireServerReady() {
        serverReady = true;
        for (ModuleDescriptor descriptor : modules.values()) {
            try {
                descriptor.lifecycle().onServerReady();
            } catch (RuntimeException e) {
                LOGGER.error("[RankQuest] module '{}' lỗi trong onServerReady: {}",
                        descriptor.id(), e.toString());
            }
        }
    }

    @Override
    public synchronized void fireServerStopping() {
        for (ModuleDescriptor descriptor : modules.values()) {
            try {
                descriptor.lifecycle().onServerStopping();
            } catch (RuntimeException e) {
                LOGGER.error("[RankQuest] module '{}' lỗi trong onServerStopping: {}",
                        descriptor.id(), e.toString());
            }
        }
        serverReady = false;
    }

    public boolean serverReady() {
        return serverReady;
    }

    private static String key(String id, Class<?> type) {
        return NameKey.of(id) + "|" + type.getName();
    }

    private void persist(ModuleDescriptor descriptor) {
        if (db == null || !db.isReady()) {
            return;
        }
        db.async("core.module.register", () -> {
            try (var ps = db.connection().prepareStatement(
                    "INSERT INTO core_modules(module_id, version, api_version, required_deps, "
                            + "optional_deps, registered_at) VALUES (?,?,?,?,?,?) "
                            + "ON CONFLICT(module_id) DO UPDATE SET version = excluded.version, "
                            + "api_version = excluded.api_version, "
                            + "required_deps = excluded.required_deps, "
                            + "optional_deps = excluded.optional_deps, "
                            + "registered_at = excluded.registered_at")) {
                ps.setString(1, NameKey.of(descriptor.id()));
                ps.setString(2, descriptor.version());
                ps.setInt(3, descriptor.apiVersion());
                ps.setString(4, String.join(",", descriptor.requiredModules()));
                ps.setString(5, String.join(",", descriptor.optionalModules()));
                ps.setLong(6, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (java.sql.SQLException e) {
                LOGGER.warn("[RankQuest] không ghi được module registry: {}", e.toString());
            }
        });
    }

    /** Dung trong test: xoa trang thai (khong dung luc chay). */
    public synchronized void reset() {
        modules.clear();
        services.clear();
        serverReady = false;
    }

    /** Tien ich: API version cua Core ma module co the yeu cau. */
    public static int coreApiVersion() {
        return RankQuestAPI.API_VERSION;
    }
}
