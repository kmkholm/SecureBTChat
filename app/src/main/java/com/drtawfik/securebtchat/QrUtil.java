package com.drtawfik.securebtchat;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

import java.util.HashMap;
import java.util.Map;

/**
 * QR helpers for Wi-Fi connect.
 *
 * The host encodes its address as securebt://wifi?host=IP&port=PORT&name=NAME.
 * A guest scans it and connects instantly — no typing IPs. This only carries
 * transport coordinates; the end-to-end key exchange still runs afterwards,
 * so a scanned QR never weakens the encryption or bypasses the safety code.
 */
public final class QrUtil {

    public static final String SCHEME = "securebt://wifi";

    private QrUtil() {
    }

    public static String buildWifiPayload(String host, int port, String name) {
        StringBuilder sb = new StringBuilder(SCHEME).append("?host=").append(host).append("&port=").append(port);
        if (name != null && !name.isEmpty()) {
            sb.append("&name=").append(android.net.Uri.encode(name));
        }
        return sb.toString();
    }

    public static class WifiTarget {
        public final String host;
        public final int port;
        public final String name;

        WifiTarget(String host, int port, String name) {
            this.host = host;
            this.port = port;
            this.name = name;
        }
    }

    public static WifiTarget parseWifiPayload(String payload) {
        if (payload == null || !payload.startsWith(SCHEME)) return null;
        try {
            android.net.Uri uri = android.net.Uri.parse(payload);
            String host = uri.getQueryParameter("host");
            String portStr = uri.getQueryParameter("port");
            String name = uri.getQueryParameter("name");
            if (host == null || portStr == null) return null;
            return new WifiTarget(host, Integer.parseInt(portStr), name);
        } catch (Exception e) {
            return null;
        }
    }

    public static Bitmap generate(String text, int size) {
        try {
            Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 1);
            BitMatrix matrix = new MultiFormatWriter()
                    .encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            int[] pixels = new int[w * h];
            for (int y = 0; y < h; y++) {
                int offset = y * w;
                for (int x = 0; x < w; x++) {
                    pixels[offset + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
                }
            }
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bmp.setPixels(pixels, 0, w, 0, 0, w, h);
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }
}
