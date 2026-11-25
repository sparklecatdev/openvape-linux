package org.lwjgl.input;
public final class Keyboard {
    private static int event;
    public static int gameEvents;
    public static boolean next() { return ++event <= 2; }
    public static int getEventKey() { return 30; }
    public static boolean getEventKeyState() { return event == 1; }
    public static char getEventCharacter() { return event == 1 ? 'a' : 0; }
    public static String getKeyName(int key) { return key == 30 ? "A" : "MOCK"; }
    public static boolean isCreated() { return true; }
    public static boolean isKeyDown(int key) { return key == 30; }
}
