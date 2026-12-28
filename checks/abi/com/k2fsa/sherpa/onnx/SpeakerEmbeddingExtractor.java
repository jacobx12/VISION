package com.k2fsa.sherpa.onnx;
public class SpeakerEmbeddingExtractor {
public SpeakerEmbeddingExtractor(android.content.res.AssetManager p0,com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig p1) {}
public native float[] compute(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native com.k2fsa.sherpa.onnx.OnlineStream createStream();
public native int dim();
public native boolean isReady(com.k2fsa.sherpa.onnx.OnlineStream p0);
public native void release();
}