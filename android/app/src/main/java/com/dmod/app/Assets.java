package com.dmod.app;

import android.content.Context;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Reads text files built into the app (loader.js and the starter mod). */
final class Assets {
    private Assets() {}

    static String read(Context ctx, String path) {
        try {
            return new String(ModSync.readAll(ctx.getAssets().open(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
