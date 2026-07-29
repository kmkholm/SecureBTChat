package com.drtawfik.securebtchat.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/** {@link Link} backed by a TCP socket over Wi-Fi / hotspot. */
public class TcpLink implements Link {
    private final Socket socket;

    public TcpLink(Socket socket) {
        this.socket = socket;
    }

    @Override
    public InputStream input() throws IOException {
        return socket.getInputStream();
    }

    @Override
    public OutputStream output() throws IOException {
        return socket.getOutputStream();
    }

    @Override
    public String address() {
        return socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "wifi";
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
