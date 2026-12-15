package io.asherman.enlight.wear;

/**
 * Shared Wear Data Layer paths, keys, and capability names for phone-watch communication.
 */
public final class WearConstants {
    public static final String PATH_CONTROLS = "/enlight/controls";
    public static final String PATH_STATES = "/enlight/states";
    public static final String PATH_RPC = "/enlight/rpc";
    public static final String PATH_RPC_REPLY = "/enlight/rpc_reply";
    public static final String PATH_REFRESH = "/enlight/refresh";

    public static final String KEY_CONTROLS_JSON = "controls";
    public static final String KEY_STATES_JSON = "states";
    public static final String KEY_STATE_VERSION = "version";
    public static final String KEY_UPDATED_AT = "updatedAt";

    public static final String CAPABILITY_PHONE = "enlight_phone";

    private WearConstants() { }
}
