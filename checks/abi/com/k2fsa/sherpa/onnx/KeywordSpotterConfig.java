package com.k2fsa.sherpa.onnx;
public class KeywordSpotterConfig {
public KeywordSpotterConfig() {}
public KeywordSpotterConfig(com.k2fsa.sherpa.onnx.FeatureConfig p0,com.k2fsa.sherpa.onnx.OnlineModelConfig p1,int p2,java.lang.String p3,float p4,float p5,int p6) {}
public native com.k2fsa.sherpa.onnx.FeatureConfig component1();
public native com.k2fsa.sherpa.onnx.OnlineModelConfig component2();
public native int component3();
public native java.lang.String component4();
public native float component5();
public native float component6();
public native int component7();
public native com.k2fsa.sherpa.onnx.KeywordSpotterConfig copy(com.k2fsa.sherpa.onnx.FeatureConfig p0,com.k2fsa.sherpa.onnx.OnlineModelConfig p1,int p2,java.lang.String p3,float p4,float p5,int p6);
public native boolean equals(java.lang.Object p0);
public native com.k2fsa.sherpa.onnx.FeatureConfig getFeatConfig();
public native java.lang.String getKeywordsFile();
public native float getKeywordsScore();
public native float getKeywordsThreshold();
public native int getMaxActivePaths();
public native com.k2fsa.sherpa.onnx.OnlineModelConfig getModelConfig();
public native int getNumTrailingBlanks();
public native int hashCode();
public native void setFeatConfig(com.k2fsa.sherpa.onnx.FeatureConfig p0);
public native void setKeywordsFile(java.lang.String p0);
public native void setKeywordsScore(float p0);
public native void setKeywordsThreshold(float p0);
public native void setMaxActivePaths(int p0);
public native void setModelConfig(com.k2fsa.sherpa.onnx.OnlineModelConfig p0);
public native void setNumTrailingBlanks(int p0);
public native java.lang.String toString();
}