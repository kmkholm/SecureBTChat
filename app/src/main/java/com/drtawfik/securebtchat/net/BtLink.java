package com.drtawfik.securebtchat.net;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothSocket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** {@link Link} backed by a Bluetooth Classic RFCOMM socket. */
@SuppressLint("MissingPermission")
public class BtLink implements Link {
    private final BluetoothSocket socket;
    private final String address;

    public BtLink(BluetoothSocket socket) {
        this.socket = socket;
        String a;
        try {
            a = socket.getRemoteDevice().getAddress();
        } catch (Exception e) {
            a = "bt";
        }
        this.address = a;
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
        return address;
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}
