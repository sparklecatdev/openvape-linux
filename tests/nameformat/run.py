"""Regression: repeated nested name hooks must not release the outer guard."""
from pathlib import Path
import os
import subprocess

repo = Path(__file__).resolve().parents[2]
build = repo / 'build/nameformat-regression'
sources = {
    'gg/vape/wrapper/impl/EntityPlayer.java': '''package gg.vape.wrapper.impl;
public final class EntityPlayer { public EntityPlayer(Object value) {} }''',
    'gg/vape/wrapper/impl/ITextComponent.java': '''package gg.vape.wrapper.impl;
public final class ITextComponent {
    private final Object value;
    public ITextComponent(Object value) {
        this.value = value instanceof ITextComponent ? ((ITextComponent)value).value : value;
    }
    public Object getObject() { return value; }
}''',
    'gg/vape/event/impl/EventNameFormat.java': '''package gg.vape.event.impl;
import gg.vape.wrapper.impl.*;
public final class EventNameFormat {
    private final ITextComponent name;
    public EventNameFormat(EntityPlayer player, ITextComponent name) { this.name = name; }
    public void fire() {}
    public ITextComponent getDisplayName() { return name; }
}''',
    'gg/vape/module/render/entity/RenderEntityContextCache.java': '''package gg.vape.module.render.entity;
import gg.vape.mapping.PlayerNameFormatCallback;
import gg.vape.wrapper.impl.*;
public final class RenderEntityContextCache {
    public static int lookups;
    public static boolean fail;
    public static ITextComponent getCustomName(EntityPlayer player) { return null; }
    public static void setCustomName(EntityPlayer player, ITextComponent name) {}
    public static ITextComponent getDisplayName(EntityPlayer player) {
        if (fail) throw new IllegalStateException("lookup failed");
        if (++lookups > 3) throw new AssertionError("recursive display-name lookup");
        // Multiple inserted hooks can run before the original method body.
        if (new PlayerNameFormatCallback(player).fire()) throw new AssertionError("first nested hook entered");
        if (new PlayerNameFormatCallback(player).fire()) throw new AssertionError("second nested hook entered");
        return new ITextComponent("Alice");
    }
}''',
    'NameFormatRegression.java': '''import gg.vape.mapping.PlayerNameFormatCallback;
import gg.vape.module.render.entity.RenderEntityContextCache;
public final class NameFormatRegression {
    public static void main(String[] args) {
        PlayerNameFormatCallback callback = new PlayerNameFormatCallback(new Object());
        if (!callback.fire() || !"Alice".equals(callback.getRawDisplayName()) ||
                RenderEntityContextCache.lookups != 1) throw new AssertionError("name lookup");
        RenderEntityContextCache.fail = true;
        try { callback.fire(); throw new AssertionError("expected lookup exception"); }
        catch (IllegalStateException expected) {}
        RenderEntityContextCache.fail = false;
        if (!callback.fire()) throw new AssertionError("guard leaked after exception");
        System.out.println("PASS: repeated nested hooks and exception cleanup");
    }
}''',
}
files = []
for name, text in sources.items():
    file = build / 'src' / name
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(text)
    files.append(str(file))
java_home = Path(os.environ['TARGET_JAVA_HOME'])
(build/'classes').mkdir(parents=True, exist_ok=True)
subprocess.run([str(java_home/'bin/javac'), '-d', str(build/'classes'), *files,
    str(repo/'src/main/java/gg/vape/mapping/InsertedEventCallback.java'),
    str(repo/'src/main/java/gg/vape/mapping/PlayerNameFormatCallback.java')], check=True)
subprocess.run([str(java_home/'bin/java'), '-cp', str(build/'classes'), 'NameFormatRegression'], check=True)
