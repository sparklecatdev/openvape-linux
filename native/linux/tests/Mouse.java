package org.lwjgl.input;
public final class Mouse {
    private static int event;
    public static int gameEvents;
    public static boolean next() { return ++event <= 2; }
    public static int getEventX() { return 10; }
    public static int getEventY() { return 20; }
    public static int getEventButton() { return 0; }
    public static boolean getEventButtonState() { return event == 1; }
    public static int getEventDWheel() { return 0; }
    public static boolean isCreated() { return true; }
    public static int getButtonCount() { return 3; }
    public static boolean isButtonDown(int button) { return button == 0; }
}
