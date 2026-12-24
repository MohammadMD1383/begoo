package app.begoo.engine;

oneway interface IEngineCallback {
    /** Recognizer events as UTF-8 JSON (see RecognizerEvent). */
    void onEvents(int id, in byte[] json);

    /** How many bytes of audio have been worked through so far, after the events for them. */
    void onProgress(int id, long bytes);
    void onFinished(int id);
    void onError(int id, String message);
}
