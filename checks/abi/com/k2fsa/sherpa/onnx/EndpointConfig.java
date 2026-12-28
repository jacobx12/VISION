package com.k2fsa.sherpa.onnx;
public class EndpointConfig {
public EndpointConfig() {}
public EndpointConfig(com.k2fsa.sherpa.onnx.EndpointRule p0,com.k2fsa.sherpa.onnx.EndpointRule p1,com.k2fsa.sherpa.onnx.EndpointRule p2) {}
public native com.k2fsa.sherpa.onnx.EndpointRule component1();
public native com.k2fsa.sherpa.onnx.EndpointRule component2();
public native com.k2fsa.sherpa.onnx.EndpointRule component3();
public native com.k2fsa.sherpa.onnx.EndpointConfig copy(com.k2fsa.sherpa.onnx.EndpointRule p0,com.k2fsa.sherpa.onnx.EndpointRule p1,com.k2fsa.sherpa.onnx.EndpointRule p2);
public native boolean equals(java.lang.Object p0);
public native com.k2fsa.sherpa.onnx.EndpointRule getRule1();
public native com.k2fsa.sherpa.onnx.EndpointRule getRule2();
public native com.k2fsa.sherpa.onnx.EndpointRule getRule3();
public native int hashCode();
public native void setRule1(com.k2fsa.sherpa.onnx.EndpointRule p0);
public native void setRule2(com.k2fsa.sherpa.onnx.EndpointRule p0);
public native void setRule3(com.k2fsa.sherpa.onnx.EndpointRule p0);
public native java.lang.String toString();
}