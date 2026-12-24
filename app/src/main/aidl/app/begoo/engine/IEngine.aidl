package app.begoo.engine;

import android.os.Bundle;
import app.begoo.engine.IEngineCallback;

/** The recognizer, running in its own process. One dictation at a time. */
interface IEngine {
    /** Loads a library and a model (paths, or "asset:" names). Blocks until ready; see EngineService for the keys. */
    Bundle load(String library, String model, String vad);

    /** Starts a dictation; events for it arrive on the callback with the same id. */
    oneway void start(int id, String language, int beam, boolean lowCpu, String vocabulary, IEngineCallback callback);

    /** 16 kHz mono PCM16, little endian. */
    oneway void push(int id, in byte[] pcm);

    /** End of audio: everything heard becomes final, then onFinished. */
    oneway void finish(int id);

    /** Drops the dictation; nothing more is reported. */
    oneway void cancel(int id);
}
