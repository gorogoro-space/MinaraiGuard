package space.gorogoro.minaraiguard;

import org.geysermc.floodgate.api.FloodgateApi;

import java.util.UUID;

/** Floodgate の API の呼び出し。Floodgate が有効なときだけ使うこと(無いとクラスが見つからない) */
final class FloodgateHook {

    private FloodgateHook() {
    }

    static boolean isBedrock(UUID id) {
        return FloodgateApi.getInstance().isFloodgatePlayer(id);
    }
}
