package net.minecraft.launchwrapper;
public final class LaunchClassLoader extends java.net.URLClassLoader {
    public LaunchClassLoader(java.net.URL[] urls) { super(urls); }
    @Override public void addURL(java.net.URL url) { super.addURL(url); }
}
