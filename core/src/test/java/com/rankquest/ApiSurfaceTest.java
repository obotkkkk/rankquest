package com.rankquest;

import com.rankquest.api.Perks;
import com.rankquest.api.RankQuestAPI;
import com.rankquest.command.CommandRegistry;
import com.rankquest.command.CoreCommands;
import com.rankquest.config.ConfigManager;
import com.rankquest.db.DatabaseManager;
import com.rankquest.economy.EconomyManager;
import com.rankquest.permission.PermissionManager;
import com.rankquest.util.Message;
import com.rankquest.util.NameKey;
import com.rankquest.util.Suggest;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ApiSurfaceTest {

    private static final List<Class<?>> API_CLASSES = List.of(
            Perks.class,
            RankQuestAPI.class,
            RankQuestAPI.TopRankHook.class,
            EconomyManager.class,
            EconomyManager.Result.class,
            DatabaseManager.class,
            ConfigManager.class,
            ConfigManager.Config.class,
            ConfigManager.BotSection.class,
            ConfigManager.AdminSection.class,
            PermissionManager.class,
            CommandRegistry.class,
            CoreCommands.class,
            Message.class,
            NameKey.class,
            Suggest.class
    );

    /** API v3: service tap trung. Snapshot rieng de thay ro thay doi trong review. */
    private static final List<Class<?>> API_V3_CLASSES = List.of(
            com.rankquest.api.economy.AccountType.class,
            com.rankquest.api.economy.AccountRef.class,
            com.rankquest.api.economy.TransactionType.class,
            com.rankquest.api.economy.TransactionRequest.class,
            com.rankquest.api.economy.TransactionResult.class,
            com.rankquest.api.economy.TransactionService.class,
            com.rankquest.api.economy.TransactionService.TransactionRecord.class,
            com.rankquest.api.economy.EconomyService.class,
            com.rankquest.api.economy.EconomyService.Currency.class,
            com.rankquest.api.tax.TaxCategory.class,
            com.rankquest.api.tax.TaxMode.class,
            com.rankquest.api.tax.TaxSide.class,
            com.rankquest.api.tax.TaxPolicy.class,
            com.rankquest.api.tax.TaxContext.class,
            com.rankquest.api.tax.TaxResult.class,
            com.rankquest.api.tax.TaxService.class,
            com.rankquest.api.event.CoreEvent.class,
            com.rankquest.api.event.CoreEvents.class,
            com.rankquest.api.event.EventBus.class,
            com.rankquest.api.event.EventBus.EventSubscription.class,
            com.rankquest.api.module.ModuleDescriptor.class,
            com.rankquest.api.module.ModuleLifecycle.class,
            com.rankquest.api.module.ModuleService.class,
            com.rankquest.api.player.PlayerService.class,
            com.rankquest.api.player.PlayerService.PlayerProfile.class,
            com.rankquest.api.pet.PetRarity.class,
            com.rankquest.api.pet.PetType.class,
            com.rankquest.api.pet.Pet.class,
            com.rankquest.api.pet.PetAbility.class,
            com.rankquest.api.pet.PetService.class,
            com.rankquest.api.storage.StorageService.class,
            com.rankquest.api.scheduler.SchedulerService.class
    );

    @Test
    void publicApiSurfacePhaiGiuNguyen() throws Exception {
        List<String> actual = surface(API_CLASSES);

        Path resourceDir = Paths.get("src/test/resources");
        Path golden = resourceDir.resolve("api-surface-v1.txt");
        Files.createDirectories(resourceDir);
        if (Files.notExists(golden)) {
            Files.write(golden, actual, StandardCharsets.UTF_8);
        }
        Files.write(resourceDir.resolve("api-surface-v2.txt"), actual, StandardCharsets.UTF_8);

        assertNothingMissing(golden, actual, "API cu bi xoa hoac doi chu ky");
    }

    /** API v3 (service tap trung) khong duoc am tham xoa/doi chu ky. */
    @Test
    void serviceApiSurfacePhaiOnDinh() throws Exception {
        List<String> actual = surface(API_V3_CLASSES);

        Path resourceDir = Paths.get("src/test/resources");
        Path golden = resourceDir.resolve("api-surface-v3.txt");
        Files.createDirectories(resourceDir);
        if (Files.notExists(golden)) {
            Files.write(golden, actual, StandardCharsets.UTF_8);
        }
        assertNothingMissing(golden, actual, "API service (v3) bi xoa hoac doi chu ky");
    }

    private static void assertNothingMissing(Path golden, List<String> actual, String message)
            throws Exception {
        List<String> missing = new ArrayList<>();
        for (String signature : Files.readAllLines(golden, StandardCharsets.UTF_8)) {
            if (!signature.isBlank() && !actual.contains(signature)) {
                missing.add(signature);
            }
        }
        assertTrue(missing.isEmpty(), message + ":\n" + String.join("\n", missing));
    }

    private static List<String> surface(List<Class<?>> apiClasses) {
        List<String> lines = new ArrayList<>();
        for (Class<?> type : apiClasses) {
            String className = type.getName();
            if (Modifier.isPublic(type.getModifiers())) {
                lines.add("CLASS " + className);
            }

            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                if (Modifier.isPublic(constructor.getModifiers())) {
                    lines.add(className + "#ctor(" + types(constructor.getParameterTypes()) + ")");
                }
            }

            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isPublic(field.getModifiers())) {
                    lines.add(className + "#" + field.getName() + ":" + field.getType().getTypeName());
                }
            }

            for (Method method : type.getDeclaredMethods()) {
                if (Modifier.isPublic(method.getModifiers())) {
                    lines.add(className + "#" + method.getName() + "("
                            + types(method.getParameterTypes()) + "):"
                            + method.getReturnType().getTypeName());
                }
            }

            if (type.isRecord()) {
                try {
                    for (var component : type.getRecordComponents()) {
                        lines.add(className + "#component:" + component.getName() + ":"
                                + component.getType().getTypeName());
                    }
                } catch (Throwable ignored) {
                    fail("Khong the doc record components cua " + className);
                }
            }
        }
        Collections.sort(lines);
        return lines;
    }

    private static String types(Class<?>[] types) {
        List<String> values = new ArrayList<>();
        for (Class<?> type : types) {
            values.add(type.getTypeName());
        }
        return String.join(",", values);
    }
}
