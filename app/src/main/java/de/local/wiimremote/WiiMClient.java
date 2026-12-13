package de.local.wiimremote;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;
import org.json.JSONObject;

final class WiiMClient {
    final String ip, pin;
    static class UntrustedDevice extends CertificateException {
        final String fingerprint;
        UntrustedDevice(String fingerprint) { super("Neues Gerätezertifikat"); this.fingerprint=fingerprint; }
    }
    WiiMClient(String ip, String pin) {
        if (!isPrivate(ip)) throw new IllegalArgumentException("Bitte lokale IPv4-Adresse eingeben.");
        this.ip=ip; this.pin=pin;
    }
    static boolean isPrivate(String ip) {
        if (!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] parts=ip.split("\\."); int[] a=new int[4];
        for (int i=0;i<4;i++) { a[i]=Integer.parseInt(parts[i]); if(a[i]>255 || !parts[i].equals(Integer.toString(a[i]))) return false; }
        return a[0]==10 || (a[0]==192 && a[1]==168) || (a[0]==172 && a[1]>=16 && a[1]<=31);
    }
    static String fingerprint(X509Certificate cert) throws CertificateException {
        try { byte[] bytes=MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()); StringBuilder out=new StringBuilder(); for(byte b:bytes) { if(out.length()>0)out.append(':'); out.append(String.format(java.util.Locale.US,"%02X",b&255)); } return out.toString(); }
        catch(GeneralSecurityException ex) { throw new CertificateException(ex); }
    }
    String request(String command) throws Exception {
        SSLContext ssl=SSLContext.getInstance("TLSv1.2");
        X509TrustManager trust=new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers(){ return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException { throw new CertificateException("Nicht unterstützt"); }
            public void checkServerTrusted(X509Certificate[] c,String a)throws CertificateException {
                if(c==null || c.length==0) throw new CertificateException("Kein Zertifikat");
                String fp=fingerprint(c[0]);
                if(pin.isEmpty()) throw new UntrustedDevice(fp);
                if(!pin.equals(fp)) throw new CertificateException("Zertifikat geändert; bitte Gerät prüfen.");
            }
        };
        ssl.init(null,new TrustManager[]{trust},new SecureRandom());
        URL url=new URL("https://"+ip+"/httpapi.asp?command="+URLEncoder.encode(command,"UTF-8"));
        HttpsURLConnection con=(HttpsURLConnection)url.openConnection(Proxy.NO_PROXY);
        con.setSSLSocketFactory(ssl.getSocketFactory());
        con.setHostnameVerifier((host,session)->host.equals(ip));
        con.setConnectTimeout(3500); con.setReadTimeout(3500); con.setInstanceFollowRedirects(false);
        try {
            if(con.getResponseCode()!=200) throw new IOException("HTTP "+con.getResponseCode());
            try(InputStream in=con.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buf=new byte[4096]; int n; while((n=in.read(buf))!=-1) { if(out.size()+n>1000000) throw new IOException("Antwort zu groß"); out.write(buf,0,n); }
                return out.toString("UTF-8").trim();
            }
        } finally {con.disconnect();}
    }
    JSONObject status() throws Exception {
        String s=request("getPlayerStatusEx");
        if(!s.startsWith("{")) s=request("getPlayerStatus");
        JSONObject j=new JSONObject(s);
        if(!j.has("vol") && !j.has("status")) throw new IOException("Keine WiiM-Statusdaten");
        return j;
    }
    void send(String command)throws Exception { String reply=request(command); if(!reply.equalsIgnoreCase("OK")) throw new IOException("WiiM: "+reply.substring(0,Math.min(reply.length(),120))); }
    static String decode(String s) {
        if(s==null || s.equalsIgnoreCase("unknown") || s.equalsIgnoreCase("unknow"))return "";
        if(s.length()>0 && s.length()%2==0 && s.matches("[0-9A-Fa-f]+")) {
            try { byte[] b=new byte[s.length()/2]; for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16); String d=new String(b,"UTF-8"); if(!d.contains("\uFFFD")&&!d.matches("(?s).*\\p{Cntrl}.*"))return d; }catch(Exception ignored){}
        }
        return s;
    }
}
