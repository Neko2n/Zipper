package dev.nekotune.zipper.definition;

/**
 * How this dependency should be loaded into the game.
 */
public enum PackMode {
    /**
     * The dependency will be force-enabled and hidden.
     * Use this for mandatory game assets.
     * All dependencies marked FORCED will be loaded before all other dependencies
     * and resources,
     * so that they may be overridden.
     */
    FORCED(true, true),

    /**
     * The dependency will be enabled by default, but users can disable it.
     */
    OPTIONAL_ENABLED(false, true),

    /**
     * The dependency will be disabled by default, but users can enable it.
     */
    OPTIONAL_DISABLED(false, false),

    /**
     * The pack is forcibly disabled and hidden.
     */
    DISABLED(true, false);

    public final boolean isHidden;
    public final boolean isOrdered;

    private PackMode(final boolean isHidden, final boolean isOrdered) {
        this.isHidden = isHidden;
        this.isOrdered = isOrdered;
    }

    public boolean matches(final ZipperPackInfo target) {
        return target.mode() == this;
    }
}