package com.k2fsa.sherpa.onnx;
public class OfflineSenseVoiceModelConfig {
public OfflineSenseVoiceModelConfig() {}
public OfflineSenseVoiceModelConfig(java.lang.String p0,java.lang.String p1,boolean p2,com.k2fsa.sherpa.onnx.QnnConfig p3) {}
public native java.lang.String component1();
public native java.lang.String component2();
public native boolean component3();
public native com.k2fsa.sherpa.onnx.QnnConfig component4();
public native com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig copy(java.lang.String p0,java.lang.String p1,boolean p2,com.k2fsa.sherpa.onnx.QnnConfig p3);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getLanguage();
public native java.lang.String getModel();
public native com.k2fsa.sherpa.onnx.QnnConfig getQnnConfig();
public native boolean getUseInverseTextNormalization();
public native int hashCode();
public native void setLanguage(java.lang.String p0);
public native void setModel(java.lang.String p0);
public native void setQnnConfig(com.k2fsa.sherpa.onnx.QnnConfig p0);
public native void setUseInverseTextNormalization(boolean p0);
public native java.lang.String toString();
}