package com.worldline.acquiring.sdk.java.communication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.worldline.acquiring.sdk.java.Communicator;

/**
 * The HTTP client library is an implementation detail of the SDK: no public or protected member of any class of the SDK may expose one of its types, and
 * the connection cannot be extended, so its internals cannot be reached either.
 */
class NoApacheTypesInApiTest {

    private static final String HTTP_CLIENT_PACKAGE = "org.apache.";

    @Test
    void testNoPublicOrProtectedMemberExposesAnHttpClientType() throws Exception {
        List<String> violations = new ArrayList<>();
        List<Class<?>> classes = sdkClasses();

        // make sure that the scan finds the classes that matter
        assertTrue(classes.contains(DefaultConnection.class));
        assertTrue(classes.contains(DefaultConnectionBuilder.class));
        assertTrue(classes.contains(Communicator.class));

        for (Class<?> type : classes) {
            if (!isVisible(type.getModifiers()) || type.isAnonymousClass() || type.isSynthetic()) {
                continue;
            }
            check(type, "super class", type.getGenericSuperclass(), violations);
            for (Type implemented : type.getGenericInterfaces()) {
                check(type, "interface", implemented, violations);
            }
            for (Field field : type.getDeclaredFields()) {
                if (isVisible(field.getModifiers()) && !field.isSynthetic()) {
                    check(type, "field " + field.getName(), field.getGenericType(), violations);
                }
            }
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                if (isVisible(constructor.getModifiers()) && !constructor.isSynthetic()) {
                    for (Type parameter : constructor.getGenericParameterTypes()) {
                        check(type, "constructor parameter", parameter, violations);
                    }
                    for (Type exception : constructor.getGenericExceptionTypes()) {
                        check(type, "constructor exception", exception, violations);
                    }
                }
            }
            for (Method method : type.getDeclaredMethods()) {
                if (isVisible(method.getModifiers()) && !method.isSynthetic()) {
                    check(type, "return type of " + method.getName(), method.getGenericReturnType(), violations);
                    for (Type parameter : method.getGenericParameterTypes()) {
                        check(type, "parameter of " + method.getName(), parameter, violations);
                    }
                    for (Type exception : method.getGenericExceptionTypes()) {
                        check(type, "exception of " + method.getName(), exception, violations);
                    }
                }
            }
        }

        assertEquals(new ArrayList<String>(), violations);
    }

    @Test
    void testConnectionCannotBeExtended() {
        assertTrue(Modifier.isFinal(DefaultConnection.class.getModifiers()));
        for (Constructor<?> constructor : DefaultConnection.class.getDeclaredConstructors()) {
            // only the constructor with the timeouts is public
            if (Modifier.isPublic(constructor.getModifiers())) {
                assertEquals(2, constructor.getParameterCount());
            }
            assertFalse(Modifier.isProtected(constructor.getModifiers()));
        }
        for (Method method : DefaultConnection.class.getDeclaredMethods()) {
            assertFalse(Modifier.isProtected(method.getModifiers()), method.toString());
        }
        for (Field field : DefaultConnection.class.getDeclaredFields()) {
            assertFalse(Modifier.isProtected(field.getModifiers()), field.toString());
        }
    }

    private static boolean isVisible(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static void check(Class<?> owner, String what, Type type, List<String> violations) {
        if (type != null && type.toString().contains(HTTP_CLIENT_PACKAGE)) {
            violations.add(owner.getName() + ": " + what + " is " + type);
        }
    }

    private static List<Class<?>> sdkClasses() throws URISyntaxException, IOException, ClassNotFoundException {
        // the folder with the classes of the SDK is the one that DefaultConnection comes from
        Path root = Paths.get(DefaultConnection.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(root), "the classes of the SDK should be in a folder, not in " + root);

        List<Class<?>> result = new ArrayList<>();
        List<Path> classFiles;
        try (Stream<Path> files = Files.walk(root)) {
            classFiles = files.filter(path -> path.toString().endsWith(".class")).collect(Collectors.toList());
        }
        for (Path classFile : classFiles) {
            String relative = root.relativize(classFile).toString();
            String name = relative.substring(0, relative.length() - ".class".length()).replace(File.separatorChar, '.');
            if ("module-info".equals(name) || name.endsWith("package-info")) {
                continue;
            }
            result.add(Class.forName(name, false, NoApacheTypesInApiTest.class.getClassLoader()));
        }
        return result;
    }
}
