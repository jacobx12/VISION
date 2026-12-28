package com.k2fsa.sherpa.onnx;
public class OnlineModelConfig {
public OnlineModelConfig() {}
public OnlineModelConfig(com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig p0,com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig p1,com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig p2,com.k2fsa.sherpa.onnx.OnlineNeMoCtcModelConfig p3,com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig p4,com.k2fsa.sherpa.onnx.KaldiModelConfig p5,java.lang.String p6,int p7,boolean p8,java.lang.String p9,java.lang.String p10,java.lang.String p11,java.lang.String p12) {}
public native com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig component1();
public native java.lang.String component10();
public native java.lang.String component11();
public native java.lang.String component12();
public native java.lang.String component13();
public native com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig component2();
public native com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig component3();
public native com.k2fsa.sherpa.onnx.OnlineNeMoCtcModelConfig component4();
public native com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig component5();
public native com.k2fsa.sherpa.onnx.KaldiModelConfig component6();
public native java.lang.String component7();
public native int component8();
public native boolean component9();
public native com.k2fsa.sherpa.onnx.OnlineModelConfig copy(com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig p0,com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig p1,com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig p2,com.k2fsa.sherpa.onnx.OnlineNeMoCtcModelConfig p3,com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig p4,com.k2fsa.sherpa.onnx.KaldiModelConfig p5,java.lang.String p6,int p7,boolean p8,java.lang.String p9,java.lang.String p10,java.lang.String p11,java.lang.String p12);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getBpeVocab();
public native boolean getDebug();
public native com.k2fsa.sherpa.onnx.KaldiModelConfig getKaldi();
public native java.lang.String getModelType();
public native java.lang.String getModelingUnit();
public native com.k2fsa.sherpa.onnx.OnlineNeMoCtcModelConfig getNeMoCtc();
public native int getNumThreads();
public native com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig getParaformer();
public native java.lang.String getProvider();
public native java.lang.String getTokens();
public native com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig getToneCtc();
public native com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig getTransducer();
public native com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig getZipformer2Ctc();
public native int hashCode();
public native void setBpeVocab(java.lang.String p0);
public native void setDebug(boolean p0);
public native void setKaldi(com.k2fsa.sherpa.onnx.KaldiModelConfig p0);
public native void setModelType(java.lang.String p0);
public native void setModelingUnit(java.lang.String p0);
public native void setNeMoCtc(com.k2fsa.sherpa.onnx.OnlineNeMoCtcModelConfig p0);
public native void setNumThreads(int p0);
public native void setParaformer(com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig p0);
public native void setProvider(java.lang.String p0);
public native void setTokens(java.lang.String p0);
public native void setToneCtc(com.k2fsa.sherpa.onnx.OnlineToneCtcModelConfig p0);
public native void setTransducer(com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig p0);
public native void setZipformer2Ctc(com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig p0);
public native java.lang.String toString();
}