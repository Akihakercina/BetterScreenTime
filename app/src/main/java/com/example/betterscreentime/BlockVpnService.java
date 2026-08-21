package com.example.betterscreentime;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;

public class BlockVpnService extends VpnService {
    private static final String TAG = "DomainBlockVpnService";

    // ---- Developer-defined blocklist. Add/remove domains here. ----
    // Blocking a domain also blocks all of its subdomains (see isBlocked()).
    private static final Set<String> BLOCKED_DOMAINS = new HashSet<>();
    static {
        BLOCKED_DOMAINS.add("youtube.com");
        BLOCKED_DOMAINS.add("googlevideo.com");
        BLOCKED_DOMAINS.add("ytimg.com");
        BLOCKED_DOMAINS.add("youtubei.googleapis.com");
        BLOCKED_DOMAINS.add("instagram.com");
        BLOCKED_DOMAINS.add("reddit.com");
        BLOCKED_DOMAINS.add("tiktok.com");
        BLOCKED_DOMAINS.add("x.com");
        BLOCKED_DOMAINS.add("facebook.com");
        BLOCKED_DOMAINS.add("threads.com");
    }
    private static final Set<String> ALWAYS_BLOCKED_DOMAINS = new HashSet<>();
    static {
        ALWAYS_BLOCKED_DOMAINS.add("pornhub.com");
        ALWAYS_BLOCKED_DOMAINS.add("xvideos.com");
        ALWAYS_BLOCKED_DOMAINS.add("ixxx.com");
        ALWAYS_BLOCKED_DOMAINS.add("xhaccess.com");
        ALWAYS_BLOCKED_DOMAINS.add("tube8.com");
        ALWAYS_BLOCKED_DOMAINS.add("eporner.com");
        ALWAYS_BLOCKED_DOMAINS.add("youjizz.com");
        ALWAYS_BLOCKED_DOMAINS.add("balkanjizz.com");
        ALWAYS_BLOCKED_DOMAINS.add("spankbang.com");
        ALWAYS_BLOCKED_DOMAINS.add("qorno.com");
        ALWAYS_BLOCKED_DOMAINS.add("redtube.com");
        ALWAYS_BLOCKED_DOMAINS.add("rule34video.com");
        ALWAYS_BLOCKED_DOMAINS.add("noodlemagazine.com");
        ALWAYS_BLOCKED_DOMAINS.add("pimpbunny.com");
        ALWAYS_BLOCKED_DOMAINS.add("xnxx.com");
        ALWAYS_BLOCKED_DOMAINS.add("fuq.com");
        ALWAYS_BLOCKED_DOMAINS.add("thepornjoy.com");
        ALWAYS_BLOCKED_DOMAINS.add("erome.com");
        ALWAYS_BLOCKED_DOMAINS.add("redgifs.com");
        ALWAYS_BLOCKED_DOMAINS.add("youporn.com");
        ALWAYS_BLOCKED_DOMAINS.add("rule34.xxx");
        ALWAYS_BLOCKED_DOMAINS.add("beeg.xxx");
    }

    private static final String VPN_ADDRESS = "10.0.0.2";
    private static final String FAKE_DNS_SERVER = "10.0.0.1"; // tun's own address acts as DNS server
    private static final String UPSTREAM_DNS = "8.8.8.8";
    private static final int DNS_PORT = 53;

    private ParcelFileDescriptor vpnInterface;
    private Thread workerThread;
    private volatile boolean running = false;

    private boolean isWithinFocusWindow() {
        SharedPreferences prefs = getSharedPreferences("focus_time_prefs", Context.MODE_PRIVATE);
        boolean hasSaved = prefs.getBoolean("focus_has_saved_once", false);
        LocalTime start;
        LocalTime end;
        if (!hasSaved) {
            start = LocalTime.of(0, 0);
            end = LocalTime.of(22, 0);
        }
        else
        {
            int startMinutes = prefs.getInt("focus_start_minutes", 0);
            int endMinutes = prefs.getInt("focus_end_minutes", 22 * 60);

            start = LocalTime.of(startMinutes / 60, startMinutes % 60);
            end = LocalTime.of(endMinutes / 60, endMinutes % 60);
        }
        Log.i("PocetakKraj",start+":"+end);
        if (start == null || end == null) {
            // User hasn't set a focus window yet — treat as "nothing configured", don't block
            return false;
        }

        LocalTime now = LocalTime.now();

        if (start.isBefore(end)) {
            return !now.isBefore(start) && now.isBefore(end);
        } else {
            return !now.isBefore(start) || now.isBefore(end); // wrap-around case
        }
    }
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) {
            return START_STICKY; // already running, nothing to do
        }
        try {
            establishVpn();
            running = true;
            workerThread = new Thread(this::runLoop, "DomainBlockVpnThread");
            workerThread.start();
            Log.i(TAG, "VPN started");
        } catch (Exception e) {
            Log.e(TAG, "Failed to establish VPN", e);
        }
        return START_STICKY;
    }
    private static final String[] BROWSER_PACKAGES = {
            "com.android.chrome",
            "org.mozilla.firefox",
            "com.opera.browser",
            "com.opera.browser.beta",
            "com.brave.browser",
            "com.sec.android.app.sbrowser",   // Samsung Internet
            "com.mi.globalbrowser",           // Mi Browser (global)
            "com.miui.globalbrowser",         // Mi Browser (some regions/older MIUI)
            "com.android.browser",            // AOSP/legacy default browser
            "com.microsoft.emmx",             // Edge
            "com.duckduckgo.mobile.android"
    };
    private void establishVpn() {
        Builder builder = new Builder();
        builder.setSession("Website Blocker");
        builder.addAddress(VPN_ADDRESS, 24);

        builder.addDnsServer(FAKE_DNS_SERVER);
        builder.addRoute(FAKE_DNS_SERVER, 32);

        for (String pkg : BROWSER_PACKAGES) {
            try {
                builder.addAllowedApplication(pkg);
            } catch (PackageManager.NameNotFoundException e) {
                // Browser not installed on this device — safe to skip
                Log.i(TAG, "Skipping not-installed browser package: " + pkg);
            }
        }

        vpnInterface = builder.establish();
        if (vpnInterface == null) {
            throw new IllegalStateException(
                    "VpnService.Builder.establish() returned null — was user consent granted?");
        }
    }

    private void runLoop() {
        try (FileInputStream in = new FileInputStream(vpnInterface.getFileDescriptor());
             FileOutputStream out = new FileOutputStream(vpnInterface.getFileDescriptor())) {

            byte[] buffer = new byte[32767];

            while (running) {
                int length = in.read(buffer);
                if (length <= 0) continue;

                byte[] packet = new byte[length];
                System.arraycopy(buffer, 0, packet, 0, length);

                try {
                    handlePacket(packet, out);
                } catch (Exception e) {
                    Log.w(TAG, "Failed to handle packet", e);
                }
            }
        } catch (IOException e) {
            Log.e(TAG, "VPN loop terminated", e);
        }
    }

    private void handlePacket(byte[] packet, FileOutputStream out) throws IOException {
        if (packet.length < 20) return; // too short to be a valid IPv4 header

        int version = (packet[0] >> 4) & 0xF;
        if (version != 4) return; // only handling IPv4 here

        int ihl = (packet[0] & 0x0F) * 4; // IP header length in bytes
        int protocol = packet[9] & 0xFF;
        if (protocol != 17) return; // 17 = UDP — DNS runs over UDP here

        int udpStart = ihl;
        if (packet.length < udpStart + 8) return;

        int srcPort = ((packet[udpStart] & 0xFF) << 8) | (packet[udpStart + 1] & 0xFF);
        int dstPort = ((packet[udpStart + 2] & 0xFF) << 8) | (packet[udpStart + 3] & 0xFF);
        if (dstPort != DNS_PORT) return; // shouldn't happen given our routing, but be safe

        int udpLength = ((packet[udpStart + 4] & 0xFF) << 8) | (packet[udpStart + 5] & 0xFF);
        int dnsStart = udpStart + 8;
        int dnsLength = udpLength - 8;
        if (dnsLength <= 0 || packet.length < dnsStart + dnsLength) return;

        byte[] dnsQuery = new byte[dnsLength];
        System.arraycopy(packet, dnsStart, dnsQuery, 0, dnsLength);

        byte[] srcIp = new byte[]{packet[12], packet[13], packet[14], packet[15]};
        byte[] dstIp = new byte[]{packet[16], packet[17], packet[18], packet[19]};

        String queriedDomain = extractDomainName(dnsQuery);
        if (queriedDomain == null) return;

        Log.i(TAG, "DNS query for: " + queriedDomain);

        byte[] dnsResponse;
        if (isBlocked(queriedDomain)) {
            Log.i(TAG, "BLOCKED: " + queriedDomain);
            dnsResponse = buildNxDomainResponse(dnsQuery);
        } else {
            dnsResponse = forwardToUpstreamDns(dnsQuery);
            if (dnsResponse == null) return; // upstream failed — silently drop, client will retry/timeout
        }

        // Swap src/dst since we're replying: our fake DNS server (was dst) becomes
        // the source, and the original requester (was src) becomes the destination.
        byte[] responsePacket = buildResponsePacket(dstIp, srcIp, DNS_PORT, srcPort, dnsResponse);
        out.write(responsePacket);
    }

    /** Exact match or any subdomain of a blocked domain (e.g. "m.example.com" for "example.com"). */
    private boolean isBlocked(String domain) {
        String d = domain.toLowerCase();
        for (String blocked : ALWAYS_BLOCKED_DOMAINS) {
            if (d.endsWith("." + blocked)) {
                Log.i("IsBlockedCheck", d + " matched SUFFIX of: " + blocked);
                return true;
            }
        }

        if (!isWithinFocusWindow()) return false;

        if (BLOCKED_DOMAINS.contains(d)) {
            Log.i("IsBlockedCheck", d + " matched EXACT entry");
            return true;
        }
        for (String blocked : BLOCKED_DOMAINS) {
            if (d.endsWith("." + blocked)) {
                Log.i("IsBlockedCheck", d + " matched SUFFIX of: " + blocked);
                return true;
            }
        }
        Log.i("IsBlockedCheck", d + " NOT blocked — forwarding upstream");
        return false;
    }

    /** Parses the QNAME out of a raw DNS query message (wire format, header is always 12 bytes). */
    private String extractDomainName(byte[] dns) {
        try {
            StringBuilder sb = new StringBuilder();
            int pos = 12;
            while (pos < dns.length) {
                int len = dns[pos] & 0xFF;
                if (len == 0) break;
                pos++;
                if (pos + len > dns.length) return null;
                if (sb.length() > 0) sb.append('.');
                sb.append(new String(dns, pos, len, "US-ASCII"));
                pos += len;
            }
            return sb.length() > 0 ? sb.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Builds a DNS response indicating NXDOMAIN (domain does not exist), reusing the
     * original query's transaction ID and question section so the requesting app/browser
     * accepts it as a genuine answer rather than a malformed packet.
     */
    private byte[] buildNxDomainResponse(byte[] query) {
        ByteBuffer buf = ByteBuffer.allocate(query.length).order(ByteOrder.BIG_ENDIAN);

        // Transaction ID — copied from the query so the client matches it up correctly
        buf.put(query[0]);
        buf.put(query[1]);

        // Flags byte 1: QR=1 (response), Opcode copied from query, AA=0, TC=0, RD copied
        int queryFlags1 = query[2] & 0xFF;
        int opcode = (queryFlags1 >> 1) & 0x0F;
        int rd = queryFlags1 & 0x01;
        int flags1 = 0x80 | (opcode << 3) | rd;
        // Flags byte 2: RA=1, Z=0, RCODE=3 (NXDOMAIN)
        int flags2 = 0x80 | 0x03;
        buf.put((byte) flags1);
        buf.put((byte) flags2);

        buf.put((byte) 0x00); buf.put((byte) 0x01); // QDCOUNT = 1
        buf.put((byte) 0x00); buf.put((byte) 0x00); // ANCOUNT = 0
        buf.put((byte) 0x00); buf.put((byte) 0x00); // NSCOUNT = 0
        buf.put((byte) 0x00); buf.put((byte) 0x00); // ARCOUNT = 0

        // Echo back the original question section verbatim (QNAME + QTYPE + QCLASS)
        buf.put(query, 12, query.length - 12);

        byte[] result = new byte[buf.position()];
        buf.rewind();
        buf.get(result);
        return result;
    }

    /**
     * Forwards the raw DNS query to a real upstream resolver and returns the raw response
     * bytes, or null on failure/timeout. Uses protect() so this socket's own traffic is
     * excluded from our VPN's routing — otherwise it would loop back into itself forever.
     */
    private byte[] forwardToUpstreamDns(byte[] query) {
        try (DatagramSocket socket = new DatagramSocket()) {
            protect(socket);
            InetAddress upstream = InetAddress.getByName(UPSTREAM_DNS);
            socket.send(new DatagramPacket(query, query.length, upstream, DNS_PORT));
            socket.setSoTimeout(5000);
            byte[] responseBuffer = new byte[4096];
            DatagramPacket inPacket = new DatagramPacket(responseBuffer, responseBuffer.length);
            socket.receive(inPacket);
            Log.i("UpstreamDns", "Got response, " + inPacket.getLength() + " bytes");
            byte[] result = new byte[inPacket.getLength()];
            System.arraycopy(responseBuffer, 0, result, 0, inPacket.getLength());
            return result;
        } catch (IOException e) {
            Log.w("UpstreamDns", "Upstream DNS forward failed for this query", e);
            return null;
        }
    }

    /** Wraps a raw DNS message in UDP + IPv4 headers so it can be written back into the tun interface. */
    private byte[] buildResponsePacket(byte[] srcIp, byte[] dstIp, int srcPort, int dstPort, byte[] dnsPayload) {
        int udpLength = 8 + dnsPayload.length;
        int totalLength = 20 + udpLength;

        ByteBuffer buf = ByteBuffer.allocate(totalLength).order(ByteOrder.BIG_ENDIAN);

        // ---- IPv4 header (20 bytes, no options) ----
        buf.put((byte) 0x45);           // version 4, IHL 5
        buf.put((byte) 0x00);           // DSCP/ECN
        buf.putShort((short) totalLength);
        buf.putShort((short) 0);        // identification
        buf.putShort((short) 0x4000);   // flags: don't fragment
        buf.put((byte) 64);             // TTL
        buf.put((byte) 17);             // protocol: UDP
        int ipChecksumPos = buf.position();
        buf.putShort((short) 0);        // checksum placeholder, patched below
        buf.put(srcIp);
        buf.put(dstIp);

        // ---- UDP header ----
        buf.putShort((short) srcPort);
        buf.putShort((short) dstPort);
        buf.putShort((short) udpLength);
        buf.putShort((short) 0);        // UDP checksum: 0 is valid/optional for IPv4 (RFC 768)

        // ---- DNS payload ----
        buf.put(dnsPayload);

        byte[] packetBytes = buf.array();

        int ipChecksum = computeChecksum(packetBytes, 0, 20);
        packetBytes[ipChecksumPos] = (byte) (ipChecksum >> 8);
        packetBytes[ipChecksumPos + 1] = (byte) ipChecksum;

        return packetBytes;
    }

    /** Standard Internet checksum (RFC 1071 one's-complement sum) over the given byte range. */
    private int computeChecksum(byte[] data, int offset, int length) {
        long sum = 0;
        int i = offset;
        while (i < offset + length - 1) {
            int word = ((data[i] & 0xFF) << 8) | (data[i + 1] & 0xFF);
            sum += word;
            i += 2;
        }
        if (i < offset + length) {
            sum += (data[i] & 0xFF) << 8;
        }
        while ((sum >> 16) != 0) {
            sum = (sum & 0xFFFF) + (sum >> 16);
        }
        return (int) (~sum & 0xFFFF);
    }

    @Override
    public void onDestroy() {
        running = false;
        try {
            if (vpnInterface != null) vpnInterface.close();
        } catch (IOException ignored) {
        }
        if (workerThread != null) workerThread.interrupt();
        Log.i(TAG, "VPN stopped");
        super.onDestroy();
    }

    @Override
    public void onRevoke() {
        // Fired if the user revokes VPN permission from system Settings directly
        Log.w(TAG, "VPN permission revoked by user");
        onDestroy();
        super.onRevoke();
    }
}