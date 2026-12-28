package com.k2fsa.sherpa.onnx;
public class OfflineRecognizer {
public OfflineRecognizer(android.content.res.AssetManager p0,com.k2fsa.sherpa.onnx.OfflineRecognizerConfig p1) {}
public static native void prependAdspLibraryPath(java.lang.String p0);
public native com.k2fsa.sherpa.onnx.OfflineStream createStream();
public native com.k2fsa.sherpa.onnx.OfflineStream createStream(java.lang.String p0);
public native void decode(com.k2fsa.sherpa.onnx.OfflineStream p0);
public native com.k2fsa.sherpa.onnx.OfflineRecognizerConfig getConfig();
public native com.k2fsa.sherpa.onnx.OfflineRecognizerResult getResult(com.k2fsa.sherpa.onnx.OfflineStream p0);
public native void release();
public native void setConfig(com.k2fsa.sherpa.onnx.OfflineRecognizerConfig p0);
}