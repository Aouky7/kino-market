package com.koreplay.player.mpv;

import android.content.Context;
import xyz.doikki.videoplayer.player.PlayerFactory;

/** Doikki factory used by the authenticated MPV plugin route. */
public final class MpvPlayerFactory extends PlayerFactory {
    public static MpvPlayerFactory create() { return new MpvPlayerFactory(); }

    @Override public MpvPlayer createPlayer(Context context) {
        return new MpvPlayer(context);
    }
}
