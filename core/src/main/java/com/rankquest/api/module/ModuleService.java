package com.rankquest.api.module;

import java.util.Collection;
import java.util.Optional;

/**
 * So dang ky module + service registry cua Core.
 *
 * <p>Module chi duoc phep truy cap Core qua interface nay (va cac API trong
 * {@code com.rankquest.api.*}); khong dung truc tiep class noi bo.</p>
 */
public interface ModuleService {

    /** Dang ky module. Tra ve false neu thieu dependency bat buoc hoac bi trung id. */
    boolean register(ModuleDescriptor descriptor);

    boolean isRegistered(String moduleId);

    Optional<ModuleDescriptor> descriptor(String moduleId);

    Collection<ModuleDescriptor> modules();

    /** Cac dependency bat buoc chua dang ky (rong = hop le). */
    Collection<String> missingDependencies(String moduleId);

    /** Dang ky service dung chung cho module khac lay ra. */
    <T> void registerService(String id, Class<T> type, T instance);

    <T> Optional<T> service(String id, Class<T> type);

    <T> T requireService(String id, Class<T> type);

    <T> void unregisterService(String id, Class<T> type);

    /** Chay hook onServerReady cho tat ca module (goi 1 lan khi server start). */
    void fireServerReady();

    /** Chay hook onServerStopping (goi khi server stop). */
    void fireServerStopping();
}
