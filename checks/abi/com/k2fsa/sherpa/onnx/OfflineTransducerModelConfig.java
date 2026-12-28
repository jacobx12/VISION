package com.k2fsa.sherpa.onnx;
public class OfflineTransducerModelConfig {
public OfflineTransducerModelConfig() {}
public OfflineTransducerModelConfig(java.lang.String p0,java.lang.String p1,java.lang.String p2,com.k2fsa.sherpa.onnx.QnnConfig p3) {}
public native java.lang.String component1();
public native java.lang.String component2();
public native java.lang.String component3();
public native com.k2fsa.sherpa.onnx.QnnConfig component4();
public native com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig copy(java.lang.String p0,java.lang.String p1,java.lang.String p2,com.k2fsa.sherpa.onnx.QnnConfig p3);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getDecoder();
public native java.lang.String getEncoder();
public native java.lang.String getJoiner();
public native com.k2fsa.sherpa.onnx.QnnConfig getQnnConfig();
public native int hashCode();
public native void setDecoder(java.lang.String p0);
public native void setEncoder(java.lang.String p0);
public native void setJoiner(java.lang.String p0);
public native void setQnnConfig(com.k2fsa.sherpa.onnx.QnnConfig p0);
public native java.lang.String toString();
}