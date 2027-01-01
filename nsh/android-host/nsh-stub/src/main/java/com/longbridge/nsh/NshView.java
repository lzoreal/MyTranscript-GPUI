package com.longbridge.nsh;

/** Compile-time stub of NSH's Android view; supplied by NSH's runtime dex at runtime. */
public class NshView {
    public interface HostHandler {
        void handle(Object data, NshHostReply reply);
    }

    public void handle(String name, HostHandler handler) {}

    public boolean send(String name, Object data) {
        return false;
    }

    public boolean setParams(Object params) {
        return false;
    }
}
