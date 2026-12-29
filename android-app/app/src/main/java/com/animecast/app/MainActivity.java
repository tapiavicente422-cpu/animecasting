package com.animecast.app;

import android.app.*;
import android.os.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.content.*;
import android.widget.*;
import java.net.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    final int bg=Color.rgb(18,20,27), panel=Color.rgb(31,35,46), accent=Color.rgb(119,91,220), muted=Color.rgb(174,180,197);
    LinearLayout root, body;
    EditText ipField, urlField;
    String rokuIp="";
    final String[][] anime={
        {"86 EIGHTY-SIX","2 temporadas","Drama • Ciencia ficción"},
        {"That Time I Got Reincarnated as a Slime","Varias temporadas","Fantasía • Aventura"},
        {"Black Clover","Serie principal","Acción • Fantasía"},
        {"Bungo Stray Dogs","Varias temporadas","Acción • Misterio"}
    };
    public void onCreate(Bundle b){super.onCreate(b); showCatalog();}
    TextView text(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    void base(String subtitle){
        root=new LinearLayout(this);root.setOrientation(1);root.setPadding(20,18,20,16);root.setBackgroundColor(bg);
        ScrollView sc=new ScrollView(this); body=new LinearLayout(this);body.setOrientation(1);body.setPadding(0,8,0,20);
        TextView brand=text("AnimeCast",30,Color.WHITE);brand.setTypeface(null,Typeface.BOLD);root.addView(brand);
        TextView sub=text(subtitle,14,muted);root.addView(sub);
        root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));sc.addView(body);
        setContentView(root);
    }
    GradientDrawableLike shape(int color){return new GradientDrawableLike(color);}
    class GradientDrawableLike extends android.graphics.drawable.GradientDrawable{GradientDrawableLike(int c){setColor(c);setCornerRadius(18);}}
    void button(LinearLayout parent,String label,Runnable run){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setTextSize(15);b.setBackground(new GradientDrawableLike(accent));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,54);p.topMargin=9;parent.addView(b,p);b.setOnClickListener(v->run.run());
    }
    void card(String title,String detail,Runnable click){
        LinearLayout c=new LinearLayout(this);c.setOrientation(1);c.setPadding(16,14,16,14);c.setBackground(new GradientDrawableLike(panel));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=10;body.addView(c,p);
        TextView h=text(title,18,Color.WHITE);h.setTypeface(null,Typeface.BOLD);c.addView(h);
        TextView d=text(detail,13,muted);LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(-1,-2);dp.topMargin=4;c.addView(d,dp);
        c.setOnClickListener(v->click.run());
    }
    void showCatalog(){
        base("Catálogo de anime • Reproduce o envía a Roku");
        TextView info=text("Selecciona una serie para ver sus temporadas. Para reproducir, introduce una URL directa de vídeo compatible (MP4 o HLS .m3u8).",14,muted);body.addView(info);
        for(String[] a:anime)card(a[0],a[1]+"  •  "+a[2],()->showAnime(a));
        card("Reproducir una URL","Abre un enlace MP4 o M3U8 desde tu lista",()->showPlayer("Reproducción directa"));
        card("Conectar Roku","Configura la dirección IP local de tu televisor",()->showRoku());
    }
    void showAnime(String[] a){
        base(a[0]);TextView desc=text(a[2]+"\n\nTemporadas disponibles como catálogo. Los enlaces de episodios deben agregarse desde una fuente de vídeo.",14,muted);body.addView(desc);
        int count=a[0].startsWith("86")?2:a[0].startsWith("Black")?1:4;
        for(int i=1;i<=count;i++){final int n=i;button(body,"Temporada "+i,()->showPlayer(a[0]+" • Temporada "+n));}
        button(body,"Agregar enlace de episodio",()->showPlayer(a[0]));
        button(body,"Volver al catálogo",()->showCatalog());
    }
    void showPlayer(String title){
        base(title);
        TextView note=text("Pega el enlace directo del episodio. AnimeCast lo enviará al Roku por la red local; el enlace debe ser accesible desde el televisor.",14,muted);body.addView(note);
        urlField=new EditText(this);urlField.setSingleLine(true);urlField.setHint("https://servidor/video.m3u8");urlField.setTextColor(Color.WHITE);urlField.setHintTextColor(muted);urlField.setPadding(14,12,14,12);urlField.setBackground(new GradientDrawableLike(panel));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=18;body.addView(urlField,p);
        button(body,"ENVIAR A ROKU",()->sendToRoku());
        button(body,"VOLVER",()->showCatalog());
        TextView help=text("Formatos habituales: .mp4 y .m3u8. No se incluyen enlaces pirateados ni fuentes externas preconfiguradas.",12,muted);body.addView(help);
    }
    void showRoku(){
        base("Conectar con Roku");
        body.addView(text("IP local del Roku (Ajustes > Red > Acerca de):",14,muted));
        ipField=new EditText(this);ipField.setSingleLine(true);ipField.setHint("192.168.1.50");ipField.setTextColor(Color.WHITE);ipField.setHintTextColor(muted);ipField.setBackground(new GradientDrawableLike(panel));body.addView(ipField);
        button(body,"PROBAR CONEXIÓN",()->testRoku());
        button(body,"GUARDAR Y VOLVER",()->{rokuIp=ipField.getText().toString().trim();showCatalog();});
    }
    void testRoku(){
        String ip=ipField.getText().toString().trim();if(ip.isEmpty()){toast("Introduce la IP del Roku");return;}
        new Thread(()->{try{HttpURLConnection c=(HttpURLConnection)new URL("http://"+ip+":8060/query/device-info").openConnection();c.setConnectTimeout(4000);c.setReadTimeout(4000);int code=c.getResponseCode();runOnUiThread(()->toast(code==200?"Roku encontrado":"Respuesta del Roku: "+code));c.disconnect();}catch(Exception e){runOnUiThread(()->toast("No se pudo conectar. Revisa la IP y que ambos estén en la misma Wi-Fi."));}}).start();
    }
    void sendToRoku(){
        String url=urlField.getText().toString().trim();if(url.isEmpty()){toast("Pega primero el enlace del episodio");return;}
        if(!(url.startsWith("http://")||url.startsWith("https://"))){toast("El enlace debe comenzar con http:// o https://");return;}
        if(rokuIp.isEmpty()){showRoku();toast("Configura primero la IP del Roku");return;}
        new Thread(()->{try{
            URL endpoint=new URL("http://"+rokuIp+":8060/input");
            HttpURLConnection c=(HttpURLConnection)endpoint.openConnection();c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
            String type=url.toLowerCase(Locale.ROOT).contains(".m3u8")?"hls":"video";
            String data="url="+java.net.URLEncoder.encode(url,"UTF-8")+"&mediaType="+type;
            c.getOutputStream().write(data.getBytes("UTF-8"));int code=c.getResponseCode();c.disconnect();
            runOnUiThread(()->toast(code>=200&&code<300?"Solicitud enviada al Roku":"Roku respondió: "+code));
        }catch(Exception e){runOnUiThread(()->toast("No se pudo enviar. Comprueba la IP y la conexión."));}}).start();
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    @Override public void onBackPressed(){showCatalog();}
}
