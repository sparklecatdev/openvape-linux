package gg.vape.mapping;

import gg.vape.mapping.MappingClassBytecodeResolver;
import gg.vape.runtime.NativeBridge;
import javassist.ByteArrayClassPath;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.NotFoundException;
import javassist.bytecode.Descriptor;
import java.util.HashSet;
import java.util.Set;

public class BytecodeClassPool
extends ClassPool {
    private final MappingClassBytecodeResolver W;
    private final Set<String> resolvedIntermediaryClasses = new HashSet<String>();
    private final Set<String> resolvedLegacyClasses = new HashSet<String>();

    private static Exception a(Exception exception) {
        return exception;
    }

    @Override
    public CtClass get(String string) throws NotFoundException {
        this.resolveIntermediaryClassFirst(string);
        try {
            return super.get(string);
        }
        catch (NotFoundException notFoundException) {
            if (this.N(string)) {
                return super.get(string);
            }
            throw notFoundException;
        }
    }

    public BytecodeClassPool(MappingClassBytecodeResolver mappingClassBytecodeResolver) {
        super(true);
        this.W = mappingClassBytecodeResolver;
    }

    @Override
    public CtClass getOrNull(String string) {
        this.resolveIntermediaryClassFirst(string);
        CtClass ctClass = super.getOrNull(string);
        if (ctClass == null && this.N(string)) {
            ctClass = super.getOrNull(string);
        }
        return ctClass;
    }

    @Override
    protected CtClass createCtClass(String className, boolean useCache) {
        this.resolveIntermediaryClassFirst(className);
        return super.createCtClass(className, useCache);
    }

    private void resolveIntermediaryClassFirst(String className) {
        if (NativeBridge.isVanilla189Runtime()
                && className.startsWith("net.minecraft.")
                && !this.resolvedLegacyClasses.contains(className)) {
            this.resolvedLegacyClasses.add(className);
            this.N(className);
        }
        if (NativeBridge.isFabric12111Runtime()
                && className.startsWith("net.minecraft.class_")
                && !this.resolvedIntermediaryClasses.contains(className)
                && this.N(className)) {
            this.resolvedIntermediaryClasses.add(className);
        }
    }

    private boolean N(String string) {
        String className = string;
        if (className.startsWith("[")) {
            className = Descriptor.toClassName(className);
        }
        while (className.endsWith("[]")) {
            className = className.substring(0, className.length() - 2);
        }
        byte[] byArray = this.W.y(className);
        if (byArray != null) {
            this.insertClassPath(new ByteArrayClassPath(className, byArray));
            return true;
        }
        return false;
    }
}
