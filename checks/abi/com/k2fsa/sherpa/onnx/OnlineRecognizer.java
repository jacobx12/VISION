package com.k2fsa.sherpa.onnx;
public class OnlineRecognizer {
public OnlineRecognizer(android.content.res.AssetManager p0,com.k2fsa.sherpa.onnx.OnlineRecognizerConfig p1) {}
public static native void prependAdspLibraryPath(java.lang.String p0);
public native com.k2fsa.sherpa.onnx.OnlineStream createStream(java.lang.String p0);
public native void decode(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native com.k2fsa.sherpa.onnx.OnlineRecognizerConfig getConfig();
public native com.k2fsa.sherpa.onnx.OnlineRecognizerResult getResult(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native boolean isEndpoint(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native boolean isReady(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native void release();
public native void reset(com.k2fsa.sherpa.onnx.OnlineStream p0);
}