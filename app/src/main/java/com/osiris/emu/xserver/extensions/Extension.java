package com.osiris.emu.xserver.extensions;

import com.osiris.emu.xconnector.XInputStream;
import com.osiris.emu.xconnector.XOutputStream;
import com.osiris.emu.xserver.XClient;
import com.osiris.emu.xserver.errors.XRequestError;

import java.io.IOException;

public interface Extension {
    String getName();

    byte getMajorOpcode();

    byte getFirstErrorId();

    byte getFirstEventId();

    void handleRequest(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError;
}
