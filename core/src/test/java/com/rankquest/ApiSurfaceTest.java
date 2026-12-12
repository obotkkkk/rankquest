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

    @Test
    void publicApiSurfacePhaiGiuNguyen() throws Exception {
        List<String> actual = surface();

        Path resourceDir = Paths.get("src/test/resources");
        Path golden = resourceDir.resolve("api-surface-v1.txt");
        Files.createDirectories(resourceDir);
        if (Files.notExists(golden)) {
            Files.write(golden, actual, StandardCharsets.UTF_8);
        }
        Files.write(resourceDir.resolve("api-surface-v2.txt"), actual, StandardCharsets.UTF_8);

        List<String> expected = Files.readAllLines(golden, StandardCharsets.UTF_8);
        List<String> missing = new ArrayList<>();
        for (String signature : expected) {
            if (!signature.isBlank() && !actual.contains(signature)) {
                missing.add(signature);
            }
        }
        assertTrue(missing.isEmpty(),
                "API cu bi xoa hoac doi chu ky:\n" + String.join("\n", missing));
    }

    private static List<String> surface() {
        List<String> lines = new ArrayList<>();
        for (Class<?> type : API_CLASSES) {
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
