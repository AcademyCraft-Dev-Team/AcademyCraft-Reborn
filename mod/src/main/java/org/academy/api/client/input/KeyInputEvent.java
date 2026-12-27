package org.academy.api.client.input;

public class KeyInputEvent extends InputControlEvent {
    public int key;
    public int scanCode;
    public int action;
    public int modifiers;

    public KeyInputEvent(
            int key,
            int scanCode,
            int action,
            int modifiers
    ) {
        this.key = key;
        this.scanCode = scanCode;
        this.action = action;
        this.modifiers = modifiers;
    }
}
