package com.k2fsa.sherpa.onnx;
public class EndpointRule {
public EndpointRule(boolean p0,float p1,float p2) {}
public native boolean component1();
public native float component2();
public native float component3();
public native com.k2fsa.sherpa.onnx.EndpointRule copy(boolean p0,float p1,float p2);
public native boolean equals(java.lang.Object p0);
public native float getMinTrailingSilence();
public native float getMinUtteranceLength();
public native boolean getMustContainNonSilence();
public native int hashCode();
public native void setMinTrailingSilence(float p0);
public native void setMinUtteranceLength(float p0);
public native void setMustContainNonSilence(boolean p0);
public native java.lang.String toString();
}