package cn.kycraft.kuayue.overhead_line.client;

import net.neoforged.bus.api.SubscribeEvent;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

/** Guards the NeoForge mod-load rule that @SubscribeEvent parameters must not be abstract event types. */
class EventSubscriberRegistrationTest {
    @Test
    void everySubscribeEventParameterIsAConcreteEventType() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Set<String> classNames = new HashSet<>();
        for (String entry : System.getProperty("java.class.path").split(java.io.File.pathSeparator)) {
            File path = new File(entry);
            if (path.isDirectory()) {
                File packageDir = new File(path, "cn/kycraft/kuayue");
                if (packageDir.isDirectory()) collectFromDirectory(packageDir, "cn.kycraft.kuayue", classNames);
            } else if (path.isFile() && path.getName().endsWith(".jar")) {
                try (JarFile jar = new JarFile(path)) {
                    Enumeration<JarEntry> entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (name.startsWith("cn/kycraft/kuayue/") && name.endsWith(".class")
                                && !name.endsWith("package-info.class")) {
                            classNames.add(name.substring(0, name.length() - 6).replace('/', '.'));
                        }
                    }
                } catch (java.io.IOException ignored) {
                }
            }
        }
        assertFalse(classNames.isEmpty(), "no KuaYue classes found on the test classpath");
        assertTrue(classNames.contains(OverheadLineRenderEvents.class.getName()));

        List<String> violations = new ArrayList<>();
        int subscribers = 0;
        for (String name : classNames) {
            Class<?> type;
            if (name.contains(".mixins.")) continue;
            try {
                type = Class.forName(name, false, loader);
            } catch (Throwable unavailable) {
                continue;
            }
            for (Method method : type.getDeclaredMethods()) {
                if (!method.isAnnotationPresent(SubscribeEvent.class)) continue;
                subscribers++;
                for (Class<?> parameter : method.getParameterTypes()) {
                    if (Modifier.isAbstract(parameter.getModifiers())) {
                        violations.add(type.getName() + "#" + method.getName() + "(" + parameter.getName() + ")");
                    }
                }
            }
        }
        assertTrue(subscribers > 0, "expected to inspect KuaYue event subscribers");
        assertTrue(violations.isEmpty(),
                "NeoForge rejects abstract @SubscribeEvent parameter types: " + violations);
    }

    private static void collectFromDirectory(File root, String packageName, Set<String> out) {
        File[] children = root.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                collectFromDirectory(child, packageName + "." + child.getName(), out);
            } else if (child.getName().endsWith(".class") && !child.getName().equals("package-info.class")) {
                out.add(packageName + "." + child.getName().substring(0, child.getName().length() - 6));
            }
        }
    }
}
