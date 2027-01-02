package com.varispeed.player.discord

/** Native functions in discord_bridge.cpp. Only call these when [load] returned true. */
internal object DiscordBridge {
    /** False in builds made without the Discord SDK. */
    fun load(): Boolean = runCatching { System.loadLibrary("musivar_discord") }.isSuccess

    external fun start(applicationId: Long)
    external fun update(details: ByteArray, state: ByteArray, image: ByteArray, imageText: ByteArray, startMs: Long, endMs: Long)
    external fun clear()
    external fun runCallbacks()
    external fun state(): Int
    external fun error(): ByteArray
    external fun log(): ByteArray
}
