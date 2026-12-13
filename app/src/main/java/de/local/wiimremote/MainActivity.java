package de.local.wiimremote;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.net.wifi.WifiManager;
import android.view.*;
import android.widget.*;
import android.text.InputType;
import org.json.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    final Handler ui=new Handler();
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final ArrayList<View> controls=new ArrayList<>();
    TextView connection,title,artist,volume,playState; EditText address; SeekBar seek;
    SharedPreferences prefs; WiiMClient client; boolean busy=false, active=false, dragging=false; int generation=0; int currentVol=-1;
    final Runnable tick=new Runnable(){public void run(){if(active){refresh();ui.postDelayed(this,3500);}}};
    int dp(int d){return (int)(d*getResources().getDisplayMetrics().density+.5f);}
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);t.setPadding(0,dp(6),0,dp(6));return t;}
    Button button(String s,Runnable action,boolean controlled){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(17);b.setMinHeight(dp(54));b.setOnClickListener(v->action.run());if(controlled)controls.add(b);return b;}
    void add(LinearLayout r,View v){r.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    void heading(LinearLayout root,String s){root.addView(text(s,17,0xff80c8b2));}
    @Override public void onCreate(Bundle b){super.onCreate(b);prefs=getSharedPreferences("devices",MODE_PRIVATE);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(24),dp(16),dp(24),dp(20));scroll.addView(root);setContentView(scroll);
        root.addView(text("WiiM Ultra  /  Remote",30,Color.WHITE));
        LinearLayout connect=row();address=new EditText(this);address.setSingleLine(true);address.setInputType(InputType.TYPE_CLASS_PHONE);address.setHint("192.168.178.30");address.setText(prefs.getString("lastIp",""));address.setContentDescription("IP-Adresse des WiiM");add(connect,address);add(connect,button("Verbinden",()->connect(address.getText().toString().trim()),false));add(connect,button("Suchen",()->discover(),false));root.addView(connect);
        connection=text("Nicht verbunden",16,0xffaeb9c4);root.addView(connection);
        title=text("Keine Wiedergabe",26,Color.WHITE);artist=text("",18,0xffaeb9c4);playState=text("",15,0xff80c8b2);root.addView(title);root.addView(artist);root.addView(playState);
        LinearLayout transport=row();add(transport,button("|◀  Zurück",()->send("setPlayerCmd:prev"),true));add(transport,button("Play / Pause",()->send("setPlayerCmd:onepause"),true));add(transport,button("Weiter  ▶|",()->send("setPlayerCmd:next"),true));root.addView(transport);
        heading(root,"LAUTSTÄRKE");volume=text("– %",24,Color.WHITE);root.addView(volume);seek=new SeekBar(this);seek.setMax(100);controls.add(seek);root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean from){if(from)volume.setText(p+" %");}public void onStartTrackingTouch(SeekBar s){dragging=true;}public void onStopTrackingTouch(SeekBar s){dragging=false;int n=s.getProgress();if(n>60 && n>currentVol){new AlertDialog.Builder(MainActivity.this).setTitle("Hohe Lautstärke").setMessage(n+" % einstellen?").setPositiveButton("Ja",(d,w)->send("setPlayerCmd:vol:"+n)).setNegativeButton("Abbrechen",(d,w)->refresh()).setOnCancelListener(d->refresh()).show();}else send("setPlayerCmd:vol:"+n);}});
        LinearLayout vr=row();add(vr,button("−",()->adjust(-1),true));add(vr,button("Stumm",()->send("setPlayerCmd:mute:1"),true));add(vr,button("Ton an",()->send("setPlayerCmd:mute:0"),true));add(vr,button("+",()->adjust(1),true));root.addView(vr);
        heading(root,"EINGANG");String[][] src={{"WLAN","wifi"},{"HDMI ARC","HDMI"},{"Phono","phono"},{"Optisch","optical"},{"Line In","line-in"},{"Bluetooth","bluetooth"},{"USB-Speicher","udisk"}};
        for(int i=0;i<src.length;i+=3){LinearLayout r=row();for(int k=i;k<Math.min(i+3,src.length);k++){final String mode=src[k][1];add(r,button(src[k][0],()->switchSource(mode),true));}root.addView(r);}
        heading(root,"GESPEICHERTE FAVORITEN");LinearLayout presets=row();add(presets,button("Favoriten anzeigen",()->listPresets(),true));root.addView(presets);
        root.addView(text("Nur Heimnetz · Version 0.1 · unabhängige Testversion",14,0xffaeb9c4));enable(false);
        if(!address.getText().toString().isEmpty())connect(address.getText().toString());
    }
    @Override protected void onResume(){super.onResume();active=true;ui.removeCallbacks(tick);ui.post(tick);}
    @Override protected void onPause(){active=false;ui.removeCallbacks(tick);super.onPause();}
    @Override protected void onDestroy(){generation++;worker.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();}
    void enable(boolean on){for(View v:controls)v.setEnabled(on);}
    void connect(String ip){if(!WiiMClient.isPrivate(ip)){connection.setText("Bitte eine lokale IPv4-Adresse eingeben.");return;}
        int g=++generation;busy=true;client=null;currentVol=-1;enable(false);connection.setText("Verbinde mit "+ip+" …");
        WiiMClient next=new WiiMClient(ip,prefs.getString("pin_"+ip,""));worker.execute(()->{try{JSONObject status=next.status();ui.post(()->{if(g!=generation)return;busy=false;client=next;prefs.edit().putString("lastIp",ip).apply();apply(status);});}catch(Exception e){ui.post(()->{if(g!=generation)return;busy=false;Throwable c=e;while(c!=null && !(c instanceof WiiMClient.UntrustedDevice))c=c.getCause();if(c instanceof WiiMClient.UntrustedDevice){String fp=((WiiMClient.UntrustedDevice)c).fingerprint;new AlertDialog.Builder(this).setTitle("Neues Gerätezertifikat").setMessage("Der WiiM nutzt ein eigenes HTTPS-Zertifikat. Nur bestätigen, wenn die IP "+ip+" zu deinem WiiM im vertrauten Heimnetz gehört.\n\nSHA-256:\n"+fp).setPositiveButton("Vertrauen",(d,w)->{prefs.edit().putString("pin_"+ip,fp).apply();connect(ip);}).setNegativeButton("Abbrechen",(d,w)->connection.setText("Nicht verbunden")).show();}else fail(e);});}});
    }
    void fail(Exception e){enable(false);connection.setText("Verbindung/Befehl fehlgeschlagen: "+e.getMessage());}
    void refresh(){if(client==null||busy||dragging)return;run((c)->c.status(),j->apply((JSONObject)j));}
    interface Job{Object run(WiiMClient c)throws Exception;} interface Result{void show(Object o);}
    void run(Job job,Result result){if(client==null||busy)return;busy=true;WiiMClient c=client;int g=generation;worker.execute(()->{try{Object o=job.run(c);ui.post(()->{if(g!=generation)return;busy=false;result.show(o);});}catch(Exception e){ui.post(()->{if(g!=generation)return;busy=false;fail(e);});}});}
    void send(String command){run(c->{c.send(command);return c.status();},j->apply((JSONObject)j));}
    void switchSource(String mode){run(c->{try{c.send("setPlayerCmd:switchmode:"+mode);}catch(java.io.IOException e){if(!mode.equals("HDMI") || !e.getMessage().startsWith("WiiM:"))throw e;c.send("setPlayerCmd:switchmode:hdmi");}return c.status();},j->apply((JSONObject)j));}
    void adjust(int d){if(currentVol<0)return;int n=Math.max(0,Math.min(100,currentVol+d));if(n>60 && d>0){new AlertDialog.Builder(this).setTitle("Hohe Lautstärke").setMessage(n+" % einstellen?").setPositiveButton("Ja",(a,w)->send("setPlayerCmd:vol:"+n)).setNegativeButton("Abbrechen",null).show();}else send("setPlayerCmd:vol:"+n);}
    void apply(JSONObject j){connection.setText("Verbunden · "+client.ip);enable(true);String t=WiiMClient.decode(j.optString("Title"));String ar=WiiMClient.decode(j.optString("Artist"));String al=WiiMClient.decode(j.optString("Album"));title.setText(t.isEmpty()?"Keine Titelinformationen":t);artist.setText(ar+(al.isEmpty()?"":" · "+al));String s=j.optString("status");playState.setText((s.equals("play")?"Wiedergabe":s.equals("pause")?"Pause":s.equals("stop")?"Gestoppt":s)+(j.optInt("mute",0)==1?" · Stumm":""));currentVol=j.optInt("vol",-1);if(!dragging&&currentVol>=0){seek.setProgress(currentVol);volume.setText(currentVol+" %");}else if(currentVol<0)volume.setText("– %");}
    void listPresets(){run(c->new JSONObject(c.request("getPresetInfo")),o->{JSONArray a=((JSONObject)o).optJSONArray("preset_list");if(a==null||a.length()==0){new AlertDialog.Builder(this).setMessage("Keine Favoriten gefunden.").setPositiveButton("OK",null).show();return;}ArrayList<String> names=new ArrayList<>();ArrayList<Integer> ids=new ArrayList<>();for(int i=0;i<a.length();i++){JSONObject p=a.optJSONObject(i);if(p==null)continue;int id=p.optInt("number",-1);if(id<1||id>20)continue;String n=WiiMClient.decode(p.optString("name"));names.add(id+" · "+n);ids.add(id);}new AlertDialog.Builder(this).setTitle("WiiM-Favoriten").setItems(names.toArray(new String[0]),(d,w)->send("MCUKeyShortClick:"+ids.get(w))).setNegativeButton("Schließen",null).show();});}
    void discover(){if(busy)return;busy=true;int g=++generation;connection.setText("Suche UPnP-Geräte im WLAN …");worker.execute(()->{TreeSet<String> ips=new TreeSet<>();String err=null;WifiManager.MulticastLock lock=null;try{WifiManager wm=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);if(wm!=null){lock=wm.createMulticastLock("wiim-discovery");lock.acquire();}try(DatagramSocket socket=new DatagramSocket()){socket.setSoTimeout(350);String msg="M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n";byte[] data=msg.getBytes("US-ASCII");socket.send(new DatagramPacket(data,data.length,InetAddress.getByName("239.255.255.250"),1900));long end=SystemClock.elapsedRealtime()+3000;while(SystemClock.elapsedRealtime()<end){try{DatagramPacket p=new DatagramPacket(new byte[4096],4096);socket.receive(p);String ip=p.getAddress().getHostAddress();if(WiiMClient.isPrivate(ip))ips.add(ip);}catch(SocketTimeoutException ignored){}}}}catch(Exception e){err=e.getMessage();}finally{if(lock!=null&&lock.isHeld())lock.release();}final String error=err;ui.post(()->{if(g!=generation)return;busy=false;connection.setText(error==null?"Suche beendet":"Suche: "+error);if(ips.isEmpty()){new AlertDialog.Builder(this).setMessage("Kein UPnP-Gerät gefunden. Bitte die WiiM-IP aus dem Router oder der Netzwerkanzeige des WiiM eingeben.").setPositiveButton("OK",null).show();return;}String[] choices=ips.toArray(new String[0]);new AlertDialog.Builder(this).setTitle("UPnP-Geräte – WiiM-IP auswählen").setItems(choices,(d,w)->{address.setText(choices[w]);connect(choices[w]);}).setNegativeButton("Abbrechen",null).show();});});}
}
