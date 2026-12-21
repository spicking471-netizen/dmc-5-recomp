package com.osiris.emu.xserver;

public interface XLock extends AutoCloseable {
    @Override
    void close();
}
