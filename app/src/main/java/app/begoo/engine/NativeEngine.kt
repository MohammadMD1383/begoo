package app.begoo.engine

/** The JNI surface of libbegoo_engine.so (engine/bridge/begoo_bridge.c). Strings cross as UTF-8 bytes. */
internal object NativeEngine {
    /** The bridge version this app speaks; an engine built for another one is refused. */
    const val BRIDGE_ABI = 1

    @JvmStatic external fun nativeBridgeAbi(): Int
    @JvmStatic external fun nativeBuild(): Long
    @JvmStatic external fun nativeLibraryVersion(): Int

    @JvmStatic external fun nativeLoad(
        modelFd: Int, modelOffset: Long, modelLength: Long,
        vadFd: Int, vadOffset: Long, vadLength: Long,
    ): Long

    @JvmStatic external fun nativeThreads(engine: Long): Int
    @JvmStatic external fun nativeLanguages(engine: Long): ByteArray?
    @JvmStatic external fun nativeFree(engine: Long)

    @JvmStatic external fun nativeSessionNew(
        engine: Long, language: ByteArray, beam: Int, lowCpu: Boolean, vocabulary: ByteArray?,
    ): Long

    @JvmStatic external fun nativeSessionPush(session: Long, pcm: ShortArray, length: Int): ByteArray?
    @JvmStatic external fun nativeSessionFinish(session: Long): ByteArray?
    @JvmStatic external fun nativeSessionFree(session: Long)
}
