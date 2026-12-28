package com.k2fsa.sherpa.onnx;
public class KeywordSpotter {
public KeywordSpotter(android.content.res.AssetManager p0,com.k2fsa.sherpa.onnx.KeywordSpotterConfig p1) {}
public native com.k2fsa.sherpa.onnx.OnlineStream createStream(java.lang.String p0);
public native void decode(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native com.k2fsa.sherpa.onnx.KeywordSpotterConfig getConfig();
public native com.k2fsa.sherpa.onnx.KeywordSpotterResult getResult(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native boolean isReady(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native void release();
public native void reset(com.k2fsa.sherpa.onnx.OnlineStream p0);
}