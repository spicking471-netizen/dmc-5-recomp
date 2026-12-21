package com.osiris.emu.xserver.errors;

public class GLXBadWindow extends XRequestError {
    public GLXBadWindow(int id) {
        super(GLXError.BASE_ERROR_CODE + 12, id);
    }
}
