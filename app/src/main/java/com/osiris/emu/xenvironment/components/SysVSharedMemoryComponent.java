package com.osiris.emu.xenvironment.components;

import com.osiris.emu.sysvshm.SysVSHMConnectionHandler;
import com.osiris.emu.sysvshm.SysVSHMRequestHandler;
import com.osiris.emu.sysvshm.SysVSharedMemory;
import com.osiris.emu.xconnector.UnixSocketConfig;
import com.osiris.emu.xconnector.XConnectorEpoll;
import com.osiris.emu.xenvironment.EnvironmentComponent;
import com.osiris.emu.xserver.SHMSegmentManager;
import com.osiris.emu.xserver.XServer;

public class SysVSharedMemoryComponent extends EnvironmentComponent {
    private XConnectorEpoll connector;
    public final UnixSocketConfig socketConfig;
    private SysVSharedMemory sysVSharedMemory;
    private final XServer xServer;

    public SysVSharedMemoryComponent(XServer xServer, UnixSocketConfig socketConfig) {
        this.xServer = xServer;
        this.socketConfig = socketConfig;
    }

    @Override
    public void start() {
        if (connector != null) return;
        sysVSharedMemory = new SysVSharedMemory();
        connector = new XConnectorEpoll(socketConfig, new SysVSHMConnectionHandler(sysVSharedMemory), new SysVSHMRequestHandler());
        connector.start();

        xServer.setSHMSegmentManager(new SHMSegmentManager(sysVSharedMemory));
    }

    @Override
    public void stop() {
        if (connector != null) {
            connector.destroy();
            connector = null;
        }

        sysVSharedMemory.deleteAll();
    }
}
