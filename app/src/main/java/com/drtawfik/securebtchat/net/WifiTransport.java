package com.drtawfik.securebtchat.net;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.List;

/**
 * Wi-Fi discovery + local hotspot helpers.
 *
 * The host advertises a TCP service over NSD (mDNS) so clients on the same
 * network — a shared router OR the host's local-only hotspot — can find it
 * without typing an IP. A manual IP fallback is always available.
 */
public class WifiTransport {

    public static final String SERVICE_TYPE = "_securebtchat._tcp.";
    public static final String SERVICE_NAME = "SecureBTChat";

    public interface Discovery {
        void onHostFound(String host, int port);

        void onError(String msg);
    }

    public interface Hotspot {
        void onStarted(String ssid, String password);

        void onStopped();

        void onError(String msg);
    }

    private final Context ctx;
    private final NsdManager nsd;

    private NsdManager.RegistrationListener regListener;
    private NsdManager.DiscoveryListener discListener;
    private WifiManager.LocalOnlyHotspotReservation hotspotReservation;

    public WifiTransport(Context context) {
        this.ctx = context.getApplicationContext();
        this.nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
    }

    // ---------------- NSD service registration (host) ----------------

    public void registerService(int port) {
        unregisterService();
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(SERVICE_NAME);
        info.setServiceType(SERVICE_TYPE);
        info.setPort(port);
        regListener = new NsdManager.RegistrationListener() {
            public void onServiceRegistered(NsdServiceInfo s) {
            }

            public void onRegistrationFailed(NsdServiceInfo s, int errorCode) {
            }

            public void onServiceUnregistered(NsdServiceInfo s) {
            }

            public void onUnregistrationFailed(NsdServiceInfo s, int errorCode) {
            }
        };
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener);
        } catch (Exception ignored) {
        }
    }

    public void unregisterService() {
        if (regListener != null) {
            try {
                nsd.unregisterService(regListener);
            } catch (Exception ignored) {
            }
            regListener = null;
        }
    }

    // ---------------- NSD discovery (client) ----------------

    public void discover(Discovery cb) {
        stopDiscovery();
        discListener = new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String serviceType) {
            }

            public void onServiceFound(NsdServiceInfo service) {
                if (service.getServiceType() != null
                        && service.getServiceType().contains("securebtchat")) {
                    resolve(service, cb);
                }
            }

            public void onServiceLost(NsdServiceInfo service) {
            }

            public void onDiscoveryStopped(String serviceType) {
            }

            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                cb.onError("discovery failed (" + errorCode + ")");
            }

            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
            }
        };
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener);
        } catch (Exception e) {
            cb.onError(e.getMessage());
        }
    }

    private void resolve(NsdServiceInfo service, Discovery cb) {
        try {
            nsd.resolveService(service, new NsdManager.ResolveListener() {
                public void onResolveFailed(NsdServiceInfo s, int errorCode) {
                }

                public void onServiceResolved(NsdServiceInfo s) {
                    InetAddress host = s.getHost();
                    if (host != null) {
                        cb.onHostFound(host.getHostAddress(), s.getPort());
                    }
                }
            });
        } catch (Exception ignored) {
        }
    }

    public void stopDiscovery() {
        if (discListener != null) {
            try {
                nsd.stopServiceDiscovery(discListener);
            } catch (Exception ignored) {
            }
            discListener = null;
        }
    }

    // ---------------- Local-only hotspot (host) ----------------

    public void startHotspot(Hotspot cb) {
        WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            cb.onError("no wifi service");
            return;
        }
        try {
            wm.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                @Override
                public void onStarted(WifiManager.LocalOnlyHotspotReservation reservation) {
                    hotspotReservation = reservation;
                    String ssid = "?";
                    String pass = "?";
                    try {
                        if (Build.VERSION.SDK_INT >= 30 && reservation.getSoftApConfiguration() != null) {
                            ssid = reservation.getSoftApConfiguration().getSsid();
                            pass = reservation.getSoftApConfiguration().getPassphrase();
                        } else if (reservation.getWifiConfiguration() != null) {
                            ssid = reservation.getWifiConfiguration().SSID;
                            pass = reservation.getWifiConfiguration().preSharedKey;
                        }
                    } catch (Exception ignored) {
                    }
                    cb.onStarted(ssid, pass);
                }

                @Override
                public void onStopped() {
                    hotspotReservation = null;
                    cb.onStopped();
                }

                @Override
                public void onFailed(int reason) {
                    cb.onError("hotspot failed (" + reason + ")");
                }
            }, null);
        } catch (Throwable t) {
            cb.onError(t.getMessage());
        }
    }

    public void stopHotspot() {
        if (hotspotReservation != null) {
            try {
                hotspotReservation.close();
            } catch (Exception ignored) {
            }
            hotspotReservation = null;
        }
    }

    // ---------------- Utilities ----------------

    /**
     * Local IPv4 address to advertise for connecting.
     *
     * A phone often has several interfaces at once (Wi-Fi + mobile data +
     * hotspot). We must pick the Wi-Fi / hotspot one — advertising the
     * cellular address (rmnet…) gives guests an unreachable IP, which is the
     * classic "Wi-Fi won't connect" failure. So we score interfaces and
     * prefer wlan/ap with a private (192.168/10/172) address.
     */
    public static String localIpv4() {
        String best = null;
        int bestScore = Integer.MIN_VALUE;
        try {
            List<NetworkInterface> ifaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface nif : ifaces) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                String name = nif.getName() == null ? "" : nif.getName().toLowerCase();
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) continue;
                    String ip = addr.getHostAddress();
                    int score = 0;
                    // Prefer Wi-Fi / hotspot interfaces.
                    if (name.startsWith("wlan")) score += 100;
                    else if (name.startsWith("ap") || name.contains("swlan") || name.contains("softap"))
                        score += 90;
                    else if (name.startsWith("eth")) score += 40;
                    // Strongly avoid cellular data interfaces.
                    if (name.startsWith("rmnet") || name.contains("ccmni") || name.startsWith("pdp")
                            || name.startsWith("clat") || name.startsWith("v4-")) score -= 200;
                    // Prefer private LAN ranges typical of Wi-Fi / hotspot.
                    if (ip.startsWith("192.168.")) score += 30;
                    else if (ip.startsWith("10.")) score += 15;
                    else if (ip.startsWith("172.")) score += 15;
                    if (score > bestScore) {
                        bestScore = score;
                        best = ip;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return best;
    }
}
