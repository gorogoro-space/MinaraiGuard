package space.gorogoro.minaraiguard;

import org.geysermc.geyser.api.GeyserApi;

import java.util.UUID;

/** Geyser の API の呼び出し。Geyser-Spigot が有効なときだけ使うこと(無いとクラスが見つからない) */
final class GeyserHook {

    private GeyserHook() {
    }

    static boolean isBedrock(UUID id) {
        return GeyserApi.api().isBedrockPlayer(id);
    }
}
