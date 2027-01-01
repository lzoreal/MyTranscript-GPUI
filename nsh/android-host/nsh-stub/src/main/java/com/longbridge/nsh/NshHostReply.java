package com.longbridge.nsh;

/** Compile-time stub of the reply handle passed to NshView.HostHandler.handle. */
public class NshHostReply {
    public void resolve(Object value) {}

    public void reject(String message) {}

    public boolean isPost() {
        return false;
    }
}
