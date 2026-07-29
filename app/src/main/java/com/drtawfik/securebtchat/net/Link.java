package com.drtawfik.securebtchat.net;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * A duplex byte channel to one peer, independent of the physical transport
 * (Bluetooth RFCOMM or TCP over Wi-Fi). The chat/crypto layer only ever sees
 * this interface, so the same encryption, framing and features work over both.
 */
public interface Link extends Closeable {
    InputStream input() throws IOException;

    OutputStream output() throws IOException;

    /** Stable identifier for the remote endpoint (MAC address or IP). */
    String address();
}
