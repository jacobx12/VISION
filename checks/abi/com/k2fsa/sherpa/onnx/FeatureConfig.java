package com.k2fsa.sherpa.onnx;
public class FeatureConfig {
public FeatureConfig() {}
public FeatureConfig(int p0,int p1,float p2) {}
public native int component1();
public native int component2();
public native float component3();
public native com.k2fsa.sherpa.onnx.FeatureConfig copy(int p0,int p1,float p2);
public native boolean equals(java.lang.Object p0);
public native float getDither();
public native int getFeatureDim();
public native int getSampleRate();
public native int hashCode();
public native void setDither(float p0);
public native void setFeatureDim(int p0);
public native void setSampleRate(int p0);
public native java.lang.String toString();
}