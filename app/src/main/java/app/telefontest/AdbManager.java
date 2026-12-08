package app.telefontest;

import android.content.Context;
import android.sun.misc.BASE64Encoder;
import android.sun.security.provider.X509Factory;
import android.sun.security.x509.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;
import java.util.Random;

import io.github.muntashirakon.adb.AbsAdbConnectionManager;

/** Holds this app's ADB key + cert (saved to files, so pairing survives restarts). */
public class AdbManager extends AbsAdbConnectionManager {
    private static AdbManager INSTANCE;

    public static synchronized AdbManager get(Context c) throws Exception {
        if (INSTANCE == null) INSTANCE = new AdbManager(c.getApplicationContext());
        return INSTANCE;
    }

    private PrivateKey key;
    private Certificate cert;

    private AdbManager(Context c) throws Exception {
        setApi(34); // target (S23) runs Android 14+
        File kf = new File(c.getFilesDir(), "private.key");
        File cf = new File(c.getFilesDir(), "cert.pem");
        if (kf.exists() && cf.exists()) {
            try {
                byte[] b = new byte[(int) kf.length()];
                try (InputStream is = new FileInputStream(kf)) { int off = 0; while (off < b.length) { int r = is.read(b, off, b.length - off); if (r < 0) break; off += r; } }
                key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(b));
                try (InputStream is = new FileInputStream(cf)) { cert = CertificateFactory.getInstance("X.509").generateCertificate(is); }
            } catch (Exception e) { key = null; cert = null; }
        }
        if (key == null || cert == null) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048, new SecureRandom());
            KeyPair kp = g.generateKeyPair();
            PublicKey pub = kp.getPublic();
            key = kp.getPrivate();
            String alg = "SHA512withRSA";
            CertificateExtensions ext = new CertificateExtensions();
            ext.set("SubjectKeyIdentifier", new SubjectKeyIdentifierExtension(new KeyIdentifier(pub).getIdentifier()));
            X500Name name = new X500Name("CN=IkinciElTest");
            Date nb = new Date(System.currentTimeMillis() - 86400000L);
            Date na = new Date(System.currentTimeMillis() + 10L * 365 * 86400000L);
            ext.set("PrivateKeyUsage", new PrivateKeyUsageExtension(nb, na));
            X509CertInfo info = new X509CertInfo();
            info.set("version", new CertificateVersion(2));
            info.set("serialNumber", new CertificateSerialNumber(new Random().nextInt() & Integer.MAX_VALUE));
            info.set("algorithmID", new CertificateAlgorithmId(AlgorithmId.get(alg)));
            info.set("subject", new CertificateSubjectName(name));
            info.set("key", new CertificateX509Key(pub));
            info.set("validity", new CertificateValidity(nb, na));
            info.set("issuer", new CertificateIssuerName(name));
            info.set("extensions", ext);
            X509CertImpl impl = new X509CertImpl(info);
            impl.sign(key, alg);
            cert = impl;
            try (OutputStream os = new FileOutputStream(kf)) { os.write(key.getEncoded()); }
            try (OutputStream os = new FileOutputStream(cf)) {
                os.write(X509Factory.BEGIN_CERT.getBytes(StandardCharsets.UTF_8)); os.write('\n');
                new BASE64Encoder().encode(cert.getEncoded(), os); os.write('\n');
                os.write(X509Factory.END_CERT.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    @Override protected PrivateKey getPrivateKey() { return key; }
    @Override protected Certificate getCertificate() { return cert; }
    @Override protected String getDeviceName() { return "IkinciElTest"; }
}
