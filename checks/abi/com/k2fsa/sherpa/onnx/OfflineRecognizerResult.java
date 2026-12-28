package com.k2fsa.sherpa.onnx;
public class OfflineRecognizerResult {
public OfflineRecognizerResult(java.lang.String p0,java.lang.String[] p1,float[] p2,java.lang.String p3,java.lang.String p4,java.lang.String p5,float[] p6,int[] p7) {}
public native java.lang.String component1();
public native java.lang.String[] component2();
public native float[] component3();
public native java.lang.String component4();
public native java.lang.String component5();
public native java.lang.String component6();
public native float[] component7();
public native int[] component8();
public native com.k2fsa.sherpa.onnx.OfflineRecognizerResult copy(java.lang.String p0,java.lang.String[] p1,float[] p2,java.lang.String p3,java.lang.String p4,java.lang.String p5,float[] p6,int[] p7);
public native boolean equals(java.lang.Object p0);
public native float[] getDurations();
public native java.lang.String getEmotion();
public native java.lang.String getEvent();
public native java.lang.String getLang();
public native java.lang.String getText();
public native float[] getTimestamps();
public native java.lang.String[] getTokens();
public native int[] getWords();
public native int hashCode();
public native java.lang.String toString();
}