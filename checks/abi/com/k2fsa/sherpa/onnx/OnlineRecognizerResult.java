package com.k2fsa.sherpa.onnx;
public class OnlineRecognizerResult {
public OnlineRecognizerResult(java.lang.String p0,java.lang.String[] p1,float[] p2,float[] p3) {}
public native java.lang.String component1();
public native java.lang.String[] component2();
public native float[] component3();
public native float[] component4();
public native com.k2fsa.sherpa.onnx.OnlineRecognizerResult copy(java.lang.String p0,java.lang.String[] p1,float[] p2,float[] p3);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getText();
public native float[] getTimestamps();
public native java.lang.String[] getTokens();
public native float[] getYsProbs();
public native int hashCode();
public native java.lang.String toString();
}