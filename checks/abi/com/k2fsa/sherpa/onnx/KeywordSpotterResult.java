package com.k2fsa.sherpa.onnx;
public class KeywordSpotterResult {
public KeywordSpotterResult(java.lang.String p0,java.lang.String[] p1,float[] p2) {}
public native java.lang.String component1();
public native java.lang.String[] component2();
public native float[] component3();
public native com.k2fsa.sherpa.onnx.KeywordSpotterResult copy(java.lang.String p0,java.lang.String[] p1,float[] p2);
public native boolean equals(java.lang.Object p0);
public native java.lang.String getKeyword();
public native float[] getTimestamps();
public native java.lang.String[] getTokens();
public native int hashCode();
public native java.lang.String toString();
}