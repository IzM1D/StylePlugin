package io.github.dmcstyles;

import org.bukkit.Input;

record TestInput(boolean isForward) implements Input {
    public boolean isBackward() { return false; }
    public boolean isLeft() { return false; }
    public boolean isRight() { return false; }
    public boolean isJump() { return false; }
    public boolean isSneak() { return false; }
    public boolean isSprint() { return false; }
}
