package com.k2fsa.sherpa.onnx;
public class OfflineMoonshineModelConfig {
public OfflineMoonshineModelConfig() {}
public OfflineMoonshineModelConfig(java.lang.String p0,java.lang.String p1,java.lang.String p2,java.lang.String p3,java.lang.String p4,com.k2fsa.sherpa.onnx.QnnConfig p5) {}
public native java.lang.String component1();
public native java.lang.String component2();
public native java.lang.String component3();
public native java.lang.String component4();
public native java.lang.String component5();
public native com.k2fsa.sherpa.onnx.QnnConfig component6();
public native com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig copy(java.lang.String p0,java.lang.String p1,java.lang.String p2,java.lang.String p3,java.lang.String p4,com.k2fsa.sherpa.onnx.QnnConfig p5);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getCachedDecoder();
public native java.lang.String getEncoder();
public native java.lang.String getMergedDecoder();
public native java.lang.String getPreprocessor();
public native com.k2fsa.sherpa.onnx.QnnConfig getQnnConfig();
public native java.lang.String getUncachedDecoder();
public native int hashCode();
public native void setCachedDecoder(java.lang.String p0);
public native void setEncoder(java.lang.String p0);
public native void setMergedDecoder(java.lang.String p0);
public native void setPreprocessor(java.lang.String p0);
public native void setQnnConfig(com.k2fsa.sherpa.onnx.QnnConfig p0);
public native void setUncachedDecoder(java.lang.String p0);
public native java.lang.String toString();
}