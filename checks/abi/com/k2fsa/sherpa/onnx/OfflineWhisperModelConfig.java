package com.k2fsa.sherpa.onnx;
public class OfflineWhisperModelConfig {
public OfflineWhisperModelConfig() {}
public OfflineWhisperModelConfig(java.lang.String p0,java.lang.String p1,java.lang.String p2,java.lang.String p3,int p4,boolean p5,boolean p6,com.k2fsa.sherpa.onnx.QnnConfig p7) {}
public native java.lang.String component1();
public native java.lang.String component2();
public native java.lang.String component3();
public native java.lang.String component4();
public native int component5();
public native boolean component6();
public native boolean component7();
public native com.k2fsa.sherpa.onnx.QnnConfig component8();
public native com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig copy(java.lang.String p0,java.lang.String p1,java.lang.String p2,java.lang.String p3,int p4,boolean p5,boolean p6,com.k2fsa.sherpa.onnx.QnnConfig p7);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getDecoder();
public native boolean getEnableSegmentTimestamps();
public native boolean getEnableTokenTimestamps();
public native java.lang.String getEncoder();
public native java.lang.String getLanguage();
public native com.k2fsa.sherpa.onnx.QnnConfig getQnnConfig();
public native int getTailPaddings();
public native java.lang.String getTask();
public native int hashCode();
public native void setDecoder(java.lang.String p0);
public native void setEnableSegmentTimestamps(boolean p0);
public native void setEnableTokenTimestamps(boolean p0);
public native void setEncoder(java.lang.String p0);
public native void setLanguage(java.lang.String p0);
public native void setQnnConfig(com.k2fsa.sherpa.onnx.QnnConfig p0);
public native void setTailPaddings(int p0);
public native void setTask(java.lang.String p0);
public native java.lang.String toString();
}