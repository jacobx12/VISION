package com.k2fsa.sherpa.onnx;
public class OnlineStream {
public OnlineStream() {}
public OnlineStream(long p0) {}
public native void acceptWaveform(float[] p0,int p1);
public native java.lang.String getOption(java.lang.String p0);
public native long getPtr();
public native void inputFinished();
public native void release();
public native void setOption(java.lang.String p0,java.lang.String p1);
public native void setPtr(long p0);
public native void use(kotlin.jvm.functions.Function1 p0);
}