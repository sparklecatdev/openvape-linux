package gg.vape.reflect;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.SimpleRemapper;

/** Reads the SRG aliases for Ornithe's intermediary names from ForgeCompat. */
final class ForgeCompat189Mappings {
    private final Map<String, String> fields = new HashMap<>();
    private final Map<String, String> methods = new HashMap<>();

    ForgeCompat189Mappings() {
        Map<String, String> classes = new HashMap<>();
        List<String[]> members = new ArrayList<>();
        try (InputStream input = ForgeCompat189Mappings.class
                .getResourceAsStream("/forgecompat_mappings.gz")) {
            if (input == null) throw new IOException("Missing ForgeCompat mapping resource");
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new GZIPInputStream(input), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] columns = line.split("\t");
                    if ("C".equals(columns[0])) {
                        classes.put(columns[1], columns[2]);
                    } else if (columns.length >= 6 && !"-".equals(columns[5])) {
                        members.add(columns);
                    }
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read ForgeCompat 1.8.9 mappings", exception);
        }
        SimpleRemapper descriptors = new SimpleRemapper(classes);
        for (String[] member : members) {
            String key = classes.getOrDefault(member[1], member[1]) + "/" + member[4];
            if ("F".equals(member[0])) {
                fields.put(key, member[5]);
            } else if ("M".equals(member[0])) {
                methods.put(key + descriptors.mapMethodDesc(member[3]), member[5]);
            }
        }
        if (fields.isEmpty() || methods.isEmpty()) {
            throw new IllegalStateException("Incomplete ForgeCompat 1.8.9 mappings");
        }
    }

    String srgName(Field field) {
        return fields.get(Type.getInternalName(field.getDeclaringClass()) + "/" + field.getName());
    }

    String srgName(Method method) {
        return findMethod(method.getDeclaringClass(),
                method.getName() + Type.getMethodDescriptor(method));
    }

    // Calamus maps an override with its inherited intermediary name.
    private String findMethod(Class<?> owner, String signature) {
        if (owner == null) return null;
        String name = methods.get(Type.getInternalName(owner) + "/" + signature);
        if (name != null) return name;
        name = findMethod(owner.getSuperclass(), signature);
        if (name != null) return name;
        for (Class<?> parent : owner.getInterfaces()) {
            name = findMethod(parent, signature);
            if (name != null) return name;
        }
        return null;
    }
}
