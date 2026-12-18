package com.rankquest.api.module;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Dang ky module voi Core: khai bao phu thuoc, lifecycle hook va service rieng.
 *
 * <pre>{@code
 * RankQuestAPI.modules().register(ModuleDescriptor.builder("my-pet-mod", "1.0.0")
 *         .requires("rankquest-core")
 *         .optional("rankquest-economyshop")
 *         .build());
 * }</pre>
 */
public record ModuleDescriptor(String id,
                               String version,
                               int apiVersion,
                               List<String> requiredModules,
                               List<String> optionalModules,
                               ModuleLifecycle lifecycle) {

    public ModuleDescriptor {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("module id khong duoc rong");
        }
        version = version == null ? "0" : version;
        requiredModules = requiredModules == null ? List.of() : List.copyOf(requiredModules);
        optionalModules = optionalModules == null ? List.of() : List.copyOf(optionalModules);
        lifecycle = lifecycle == null ? ModuleLifecycle.NO_OP : lifecycle;
    }

    public static Builder builder(String id, String version) {
        return new Builder(id, version);
    }

    public Optional<ModuleLifecycle> lifecycleOptional() {
        return Optional.of(lifecycle);
    }

    public Set<String> allDependencies() {
        Set<String> all = new java.util.LinkedHashSet<>(requiredModules);
        all.addAll(optionalModules);
        return all;
    }

    public static final class Builder {
        private final String id;
        private final String version;
        private int apiVersion = 1;
        private final List<String> required = new java.util.ArrayList<>();
        private final List<String> optional = new java.util.ArrayList<>();
        private ModuleLifecycle lifecycle = ModuleLifecycle.NO_OP;

        Builder(String id, String version) {
            this.id = id;
            this.version = version;
        }

        public Builder apiVersion(int value) {
            this.apiVersion = Math.max(1, value);
            return this;
        }

        public Builder requires(String moduleId) {
            if (moduleId != null && !moduleId.isBlank()) {
                required.add(moduleId);
            }
            return this;
        }

        public Builder optional(String moduleId) {
            if (moduleId != null && !moduleId.isBlank()) {
                optional.add(moduleId);
            }
            return this;
        }

        public Builder lifecycle(ModuleLifecycle value) {
            this.lifecycle = value == null ? ModuleLifecycle.NO_OP : value;
            return this;
        }

        public ModuleDescriptor build() {
            return new ModuleDescriptor(id, version, apiVersion, required, optional, lifecycle);
        }
    }
}
