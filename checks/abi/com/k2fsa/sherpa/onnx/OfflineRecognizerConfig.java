package com.k2fsa.sherpa.onnx;
public class OfflineRecognizerConfig {
public OfflineRecognizerConfig() {}
public OfflineRecognizerConfig(com.k2fsa.sherpa.onnx.FeatureConfig p0,com.k2fsa.sherpa.onnx.OfflineModelConfig p1,com.k2fsa.sherpa.onnx.HomophoneReplacerConfig p2,java.lang.String p3,int p4,java.lang.String p5,float p6,java.lang.String p7,java.lang.String p8,float p9,com.k2fsa.sherpa.onnx.OfflineCtcFstDecoderConfig p10) {}
public native com.k2fsa.sherpa.onnx.FeatureConfig component1();
public native float component10();
public native com.k2fsa.sherpa.onnx.OfflineCtcFstDecoderConfig component11();
public native com.k2fsa.sherpa.onnx.OfflineModelConfig component2();
public native com.k2fsa.sherpa.onnx.HomophoneReplacerConfig component3();
public native java.lang.String component4();
public native int component5();
public native java.lang.String component6();
public native float component7();
public native java.lang.String component8();
public native java.lang.String component9();
public native com.k2fsa.sherpa.onnx.OfflineRecognizerConfig copy(com.k2fsa.sherpa.onnx.FeatureConfig p0,com.k2fsa.sherpa.onnx.OfflineModelConfig p1,com.k2fsa.sherpa.onnx.HomophoneReplacerConfig p2,java.lang.String p3,int p4,java.lang.String p5,float p6,java.lang.String p7,java.lang.String p8,float p9,com.k2fsa.sherpa.onnx.OfflineCtcFstDecoderConfig p10);
public native boolean equals(java.lang.Object p0);
public native float getBlankPenalty();
public native com.k2fsa.sherpa.onnx.OfflineCtcFstDecoderConfig getCtcFstDecoderConfig();
public native java.lang.String getDecodingMethod();
public native com.k2fsa.sherpa.onnx.FeatureConfig getFeatConfig();
public native java.lang.String getHotwordsFile();
public native float getHotwordsScore();
public native com.k2fsa.sherpa.onnx.HomophoneReplacerConfig getHr();
public native int getMaxActivePaths();
public native com.k2fsa.sherpa.onnx.OfflineModelConfig getModelConfig();
public native java.lang.String getRuleFars();
public native java.lang.String getRuleFsts();
public native int hashCode();
public native void setBlankPenalty(float p0);
public native void setCtcFstDecoderConfig(com.k2fsa.sherpa.onnx.OfflineCtcFstDecoderConfig p0);
public native void setDecodingMethod(java.lang.String p0);
public native void setFeatConfig(com.k2fsa.sherpa.onnx.FeatureConfig p0);
public native void setHotwordsFile(java.lang.String p0);
public native void setHotwordsScore(float p0);
public native void setHr(com.k2fsa.sherpa.onnx.HomophoneReplacerConfig p0);
public native void setMaxActivePaths(int p0);
public native void setModelConfig(com.k2fsa.sherpa.onnx.OfflineModelConfig p0);
public native void setRuleFars(java.lang.String p0);
public native void setRuleFsts(java.lang.String p0);
public native java.lang.String toString();
}