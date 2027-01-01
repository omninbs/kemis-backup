package com.kemis.backup.commands;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import java.lang.reflect.Method;

/** Supplies string command arguments; 26.4.1 only accepts SerializableArgument-based types. */
public final class StringArguments {
    private static final Method WORD = serializerFactory("word");
    private static final Method STRING = serializerFactory("string");

    private StringArguments() {}

    public static ArgumentType<String> word() { return create(WORD, StringArgumentType.word()); }

    public static ArgumentType<String> string() { return create(STRING, StringArgumentType.string()); }

    private static Method serializerFactory(String name) {
        try {
            return Class.forName("net.minecraft.commands.arguments.StringArgument").getMethod(name);
        } catch (ReflectiveOperationException e) {
            return null; // pre-26.4
        }
    }

    @SuppressWarnings("unchecked")
    private static ArgumentType<String> create(Method factory, ArgumentType<String> fallback) {
        if (factory == null) return fallback;
        try {
            return (ArgumentType<String>) factory.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not create a serializable string argument", e);
        }
    }
}
