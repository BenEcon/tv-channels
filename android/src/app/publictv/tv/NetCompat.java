package app.publictv.tv;

import android.content.Context;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/** Enable TLS 1.2 on KitKat, retaining certificate and hostname verification. */
public final class NetCompat extends SSLSocketFactory {
    private final SSLSocketFactory delegate;
    private static boolean installed;

    private NetCompat(SSLSocketFactory delegate) { this.delegate = delegate; }

    public static synchronized void install(Context context) throws Exception {
        if (installed) return;
        java.security.Security.insertProviderAt(org.conscrypt.Conscrypt.newProvider(), 1);
        TrustManagerFactory system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        system.init((KeyStore) null);
        final X509TrustManager systemTrust = find(system);
        KeyStore roots = KeyStore.getInstance(KeyStore.getDefaultType());
        roots.load(null, null);
        InputStream input = context.getAssets().open("extra-ca.pem");
        try {
            int i = 0;
            // KitKat's provider can stop after the first PEM certificate when a bundle
            // contains comments/separators. Parse each block explicitly.
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                    "-----BEGIN CERTIFICATE-----.*?-----END CERTIFICATE-----",
                    java.util.regex.Pattern.DOTALL).matcher(bytes.toString("UTF-8"));
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            while (matcher.find()) {
                Certificate cert = factory.generateCertificate(new java.io.ByteArrayInputStream(
                        matcher.group().getBytes("US-ASCII")));
                roots.setCertificateEntry("modern-public-root-" + (++i), cert);
            }
            if (i < 100) throw new IllegalStateException("内置公开证书库不完整");
            android.util.Log.i("PublicTvTLS", "Loaded public trust roots: " + i);
        } finally { input.close(); }
        TrustManagerFactory bundled = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        bundled.init(roots);
        final X509TrustManager bundleTrust = find(bundled);
        X509TrustManager trust = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() {
                X509Certificate[] a = systemTrust.getAcceptedIssuers();
                X509Certificate[] b = bundleTrust.getAcceptedIssuers();
                X509Certificate[] all = new X509Certificate[a.length + b.length];
                System.arraycopy(a, 0, all, 0, a.length);
                System.arraycopy(b, 0, all, a.length, b.length);
                return all;
            }
            public void checkClientTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                systemTrust.checkClientTrusted(chain, auth);
            }
            public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
                try { systemTrust.checkServerTrusted(chain, auth); }
                catch (CertificateException original) {
                    try { bundleTrust.checkServerTrusted(chain, auth); }
                    catch (CertificateException rejected) {
                        // Public certificate names help diagnose CDN chain changes on old firmware.
                        for (X509Certificate certificate : chain) {
                            android.util.Log.w("PublicTvTLS", "Rejected certificate: "
                                    + certificate.getSubjectX500Principal() + " issuer="
                                    + certificate.getIssuerX500Principal());
                        }
                        throw original;
                    }
                }
            }
        };
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(null, new TrustManager[]{trust}, new SecureRandom());
        HttpsURLConnection.setDefaultSSLSocketFactory(new NetCompat(tls.getSocketFactory()));
        // Deliberately retain HttpsURLConnection's default hostname verifier.
        installed = true;
    }

    private static X509TrustManager find(TrustManagerFactory factory) {
        for (TrustManager trust : factory.getTrustManagers()) {
            if (trust instanceof X509TrustManager) return (X509TrustManager) trust;
        }
        throw new IllegalStateException("系统缺少证书验证器");
    }

    private Socket enable(Socket socket) {
        if (socket instanceof SSLSocket) {
            SSLSocket ssl = (SSLSocket) socket;
            ArrayList<String> protocols = new ArrayList<String>();
            for (String protocol : ssl.getSupportedProtocols()) {
                if ("TLSv1.2".equals(protocol) || "TLSv1.3".equals(protocol)) protocols.add(protocol);
            }
            if (!protocols.isEmpty()) ssl.setEnabledProtocols(protocols.toArray(new String[protocols.size()]));
        }
        return socket;
    }
    public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
    public Socket createSocket() throws IOException { return enable(delegate.createSocket()); }
    public Socket createSocket(Socket s, String h, int p, boolean close) throws IOException { return enable(delegate.createSocket(s,h,p,close)); }
    public Socket createSocket(String h, int p) throws IOException { return enable(delegate.createSocket(h,p)); }
    public Socket createSocket(String h, int p, InetAddress a, int lp) throws IOException { return enable(delegate.createSocket(h,p,a,lp)); }
    public Socket createSocket(InetAddress h, int p) throws IOException { return enable(delegate.createSocket(h,p)); }
    public Socket createSocket(InetAddress h, int p, InetAddress a, int lp) throws IOException { return enable(delegate.createSocket(h,p,a,lp)); }
}
