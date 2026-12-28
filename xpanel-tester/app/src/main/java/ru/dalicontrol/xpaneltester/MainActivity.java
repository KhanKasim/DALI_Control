package ru.dalicontrol.xpaneltester;

import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import android.graphics.Color;
import android.provider.OpenableColumns;
import android.database.Cursor;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {
 EditText host,path; TextView status,journal; WebView web; LinearLayout root,bar,actions,exportBar; android.widget.Button viewToggle; boolean viewing=false; String origin=""; volatile boolean flashMode=false; volatile String flashBase=""; StringBuilder fullLog=new StringBuilder(); static final int REQ_EXPORT_SWF=2301; String exportHost="";
 void setViewing(boolean on){viewing=on;bar.setVisibility(on?View.GONE:View.VISIBLE);status.setVisibility(on?View.GONE:View.VISIBLE);journal.setVisibility(on?View.GONE:View.VISIBLE);actions.setVisibility(on?View.GONE:View.VISIBLE);exportBar.setVisibility(on?View.GONE:View.VISIBLE);if(viewToggle.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)viewToggle.getParent()).removeView(viewToggle);if(on){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.gravity=Gravity.END;root.addView(viewToggle,0,lp);viewToggle.setText("ВЕРНУТЬ ДИАГНОСТИКУ");}else{bar.addView(viewToggle,0);viewToggle.setText("ПРОСМОТР");}log("TEST06 режим "+(on?"просмотр":"диагностика"));}
 void log(String s){if(Looper.myLooper()!=Looper.getMainLooper()){runOnUiThread(()->log(s));return;}fullLog.append(new SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date())).append("  ").append(s).append("\n"); String[] lines=fullLog.toString().split("\n"); StringBuilder tail=new StringBuilder(); for(int i=Math.max(0,lines.length-5);i<lines.length;i++)tail.append(lines[i]).append("\n"); journal.setText(tail.toString());}
 TextView label(String s){TextView t=new TextView(this);t.setText(s);t.setTextColor(Color.WHITE);return t;}
 Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setOnClickListener(v->r.run());return b;}
 public void onCreate(Bundle b){super.onCreate(b);
 root=new LinearLayout(this);root.setOrientation(1);root.setPadding(12,8,12,8);root.setBackgroundColor(Color.rgb(28,32,38));setContentView(root);
 bar=new LinearLayout(this);root.addView(bar);
 viewToggle=button("ПРОСМОТР",()->setViewing(!viewing));bar.addView(viewToggle);
 host=new EditText(this);host.setSingleLine(true);host.setText("192.168.0.2");host.setTextColor(Color.WHITE);bar.addView(host,new LinearLayout.LayoutParams(0,-2,1));
 path=new EditText(this);path.setSingleLine(true);path.setText("/setup");path.setTextColor(Color.WHITE);bar.addView(path,new LinearLayout.LayoutParams(0,-2,1));
 bar.addView(button("Открыть",()->open()));bar.addView(button("Запустить Flash",()->startFlash()));bar.addView(button("XPanel",()->{path.setText("/XPanel/");open();}));bar.addView(button("Очистить",()->{flashMode=false;web.stopLoading();web.loadUrl("about:blank");log("Экран очищен");}));
 status=label("Готов. Только просмотр страниц, без автоматических команд.");root.addView(status);
 web=new WebView(this);web.setOnTouchListener((v,e)->{int a=e.getActionMasked();if(a==android.view.MotionEvent.ACTION_DOWN||a==android.view.MotionEvent.ACTION_UP||a==android.view.MotionEvent.ACTION_CANCEL)log("TEST06 касание "+(a==0?"DOWN":a==1?"UP":"CANCEL")+" x="+Math.round(e.getX())+" y="+Math.round(e.getY()));return false;});root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
 journal=label("");journal.setTextSize(12);journal.setMaxLines(5);root.addView(journal);
 actions=new LinearLayout(this);root.addView(actions);
 exportBar=new LinearLayout(this);root.addView(exportBar);exportBar.addView(button("Экспорт SWF — сохранить два файла для анализа",()->exportSwf()));
 Switch js=new Switch(this);js.setText("JavaScript (осторожно)");js.setTextColor(Color.WHITE);js.setChecked(false);actions.addView(js);js.setOnCheckedChangeListener((v,on)->{web.stopLoading();web.getSettings().setJavaScriptEnabled(on);web.getSettings().setDomStorageEnabled(on);log("JavaScript и DOM storage: "+(on?"ВКЛ":"ВЫКЛ")+"; откройте страницу заново");});
 actions.addView(button("Диагностика DOM",()->diagnose()));
 actions.addView(button("TCP порты",()->probePorts()));
 actions.addView(button("Ruffle API",()->diagnoseRuffle()));
 actions.addView(button("Проверить SWF",()->probeSwf()));
 actions.addView(button("Поиск конфигурации",()->probeConfig()));
 actions.addView(button("Состав ZIP",()->inspectZip()));
 actions.addView(button("Версия WebView",()->{android.content.pm.PackageInfo p=(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WebView.getCurrentWebViewPackage() : null);log(p==null?"Пакет WebView не определён":p.packageName+" "+p.versionName);}));
 actions.addView(button("Скопировать журнал",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("XPanel Tester",fullLog.toString()));Toast.makeText(this,"Скопировано",0).show();}));
 actions.addView(button("Очистить журнал",()->{fullLog.setLength(0);journal.setText("");}));
 WebSettings s=web.getSettings();s.setJavaScriptEnabled(false);s.setDomStorageEnabled(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setAllowFileAccessFromFileURLs(false);s.setAllowUniversalAccessFromFileURLs(false);s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);
 web.setWebChromeClient(new WebChromeClient(){@Override public void onConsoleMessage(String m,int l,String src){log("Console: "+m+" ["+l+"] "+src);}
 @Override public void onReceivedTitle(WebView w,String t){log("Заголовок: "+t);}});
 web.setWebViewClient(new WebViewClient(){
 boolean allowed(Uri u){return "about:blank".equals(u.toString())||(flashMode?"https://appassets.androidplatform.net".equals(u.getScheme()+"://"+u.getAuthority()):origin.equals(u.getScheme()+"://"+u.getAuthority()));}
 @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){if(!flashMode)return null;Uri u=r.getUrl();if("GET".equals(r.getMethod())&&"https://appassets.androidplatform.net".equals(u.getScheme()+"://"+u.getAuthority())&&"/setup/container.swf".equals(u.getPath())){try{return patchedContainer(u);}catch(Exception e){runOnUiThread(()->log("TEST06 ошибка: "+e));return new WebResourceResponse("text/plain","UTF-8",502,"Patch failed",null,new java.io.ByteArrayInputStream(new byte[0]));}}String local="https://appassets.androidplatform.net";if(!"GET".equals(r.getMethod())||!local.equals(u.getScheme()+"://"+u.getAuthority()))return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",null,new java.io.ByteArrayInputStream(new byte[0]));String p=u.getPath();try{WebResourceResponse routed=routeCrestron(u);if(routed!=null)return routed;if(p.startsWith("/assets/ruffle/")&&!p.contains("..")&&!p.equals("/assets/ruffle/Environment.xml")&&!p.equals("/assets/ruffle/Environment.zip")){String name=p.substring(8);String mime=name.endsWith(".wasm")?"application/wasm":name.endsWith(".js")?"text/javascript":name.endsWith(".html")?"text/html":"application/octet-stream";if(!name.endsWith(".wasm")){runOnUiThread(()->log("Ruffle asset: "+name+" "+mime));}return new WebResourceResponse(mime,name.endsWith(".wasm")?null:"UTF-8",getAssets().open(name));}boolean env=p.equals("/assets/ruffle/Environment.xml")||p.equals("/setup/Environment.xml");boolean zip=p.equals("/assets/ruffle/Environment.zip")||p.equals("/setup/Environment.zip");boolean image=p.matches("/setup/[A-Za-z0-9_-]+\\.(png|jpg|jpeg|gif)")&&u.getQuery()==null;boolean known=p.equals("/setup/container.swf")||p.equals("/setup/Dimensions.xml")||p.equals("/setup/ssl.xml");boolean safeQuery=u.getQuery()==null||u.getQuery().matches("(nocache|versionNum)=[A-Za-z0-9._-]+");if(((env||known)&&safeQuery)||(zip&&u.getQuery()==null)||image){String remotePath=env?"Environment.xml":zip?"Environment.zip":p.substring(7);runOnUiThread(()->log("Flash GET: "+remotePath));java.net.URL remote=new java.net.URL(flashBase+remotePath+(u.getQuery()==null?"":"?"+u.getQuery()));java.net.HttpURLConnection c=(java.net.HttpURLConnection)remote.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);int code=c.getResponseCode();if(code!=200){c.disconnect();throw new java.io.IOException("HTTP "+code);}java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();try(java.io.InputStream in=c.getInputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(b.size()+n>8*1024*1024)throw new java.io.IOException("Resource too large");b.write(buf,0,n);}}finally{c.disconnect();}runOnUiThread(()->log("Flash ресурс: "+p+" "+b.size()+" байт"));if(zip){byte[] data=b.toByteArray();if(data.length<4||data[0]!=80||data[1]!=75){log("Environment.zip: неверная сигнатура");return new WebResourceResponse("text/plain","UTF-8",502,"Invalid ZIP",null,new java.io.ByteArrayInputStream(new byte[0]));}log("Environment.zip: передача в Ruffle, "+data.length+" байт");}String mime=zip?"application/zip":env||p.endsWith(".xml")?"application/xml":p.endsWith(".png")?"image/png":p.endsWith(".gif")?"image/gif":image?"image/jpeg":"application/x-shockwave-flash";return new WebResourceResponse(mime,null,new java.io.ByteArrayInputStream(b.toByteArray()));}}catch(Exception e){runOnUiThread(()->log("Flash ресурс ошибка: "+p+" "+e.getMessage()));}return new WebResourceResponse("text/plain","UTF-8",404,"Not found",null,new java.io.ByteArrayInputStream(new byte[0]));}
 @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){if(!allowed(r.getUrl())){log("Заблокирован переход: "+r.getUrl());return true;}return false;}
 @Override public void onPageStarted(WebView w,String u,android.graphics.Bitmap f){status.setText("Загрузка: "+u);log("Старт: "+u);}
 @Override public void onPageFinished(WebView w,String u){status.setText("Завершено: "+u);log("Завершено: "+u);}
 @Override public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())status.setText("Ошибка: "+e.getDescription());log("Ошибка ресурса: "+e.getErrorCode()+" "+e.getDescription()+" "+r.getUrl());}
 @Override public void onReceivedHttpError(WebView w,WebResourceRequest r,WebResourceResponse e){log("HTTP "+e.getStatusCode()+" "+r.getUrl());}
 @Override public void onReceivedSslError(WebView w,SslErrorHandler h,android.net.http.SslError e){h.cancel();log("TLS ошибка; соединение отменено");}
 });
 android.content.pm.PackageInfo p=(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? WebView.getCurrentWebViewPackage() : null);log("XPanel Tester 0.2.3; JS выключен");if(p!=null)log("WebView "+p.versionName);
 }
 WebResourceResponse routeCrestron(Uri u){
 String p=u.getEncodedPath(), q=u.getEncodedQuery();
 if(p==null)return null;
 if(p.equals("/assets/ruffle/themes/Three%20Series%20Setup%20Theme%20%5BUser%5D/Three%20Series%20Setup%20Theme.xml")||p.equals("/assets/ruffle/themes/Three%20Series%20Setup%20Theme%20[User]/Three%20Series%20Setup%20Theme.xml")){
 if(q!=null&&!q.matches("nocache=[0-9]{1,12}"))return denied();
 String rel="themes/Three%20Series%20Setup%20Theme%20%5BUser%5D/Three%20Series%20Setup%20Theme.xml";
 java.net.HttpURLConnection c=null;
 try{c=(java.net.HttpURLConnection)new java.net.URL(flashBase+rel+(q==null?"":"?"+q)).openConnection();c.setRequestMethod("GET");c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);int code=c.getResponseCode();log("TEST06 theme GET /setup/themes/... HTTP "+code);if(code!=200)return new WebResourceResponse("text/plain","UTF-8",code>=400&&code<=599?code:502,"Controller response",null,new java.io.ByteArrayInputStream(new byte[0]));java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();try(java.io.InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>1048576)throw new java.io.IOException("Theme too large");out.write(b,0,n);}}log("TEST06 theme XML: "+out.size()+" байт");return new WebResourceResponse("application/xml","UTF-8",new java.io.ByteArrayInputStream(out.toByteArray()));}catch(Exception e){log("TEST06 theme ошибка: "+e);return new WebResourceResponse("text/plain","UTF-8",502,"Controller error",null,new java.io.ByteArrayInputStream(new byte[0]));}finally{if(c!=null)c.disconnect();}
 }
 if(p!=null&&p.matches("/assets/ruffle/themes/Three%20Series%20Setup%20Theme%20(\\[User\\]|%5BUser%5D)/Three%20Series%20Setup%20Theme(_image)?\\.swf")){
 if(q!=null&&!q.matches("ver=2\\.08\\.05\\.00"))return denied();
 String file=p.endsWith("_image.swf")?"Three%20Series%20Setup%20Theme_image.swf":"Three%20Series%20Setup%20Theme.swf";
 java.net.HttpURLConnection c=null;
 try{c=(java.net.HttpURLConnection)new java.net.URL(flashBase+"themes/Three%20Series%20Setup%20Theme%20%5BUser%5D/"+file+(q==null?"":"?"+q)).openConnection();c.setRequestMethod("GET");c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);int code=c.getResponseCode();log("TEST06 theme "+file+" HTTP "+code);if(code!=200)return new WebResourceResponse("text/plain","UTF-8",code>=400&&code<=599?code:502,"Controller response",null,new java.io.ByteArrayInputStream(new byte[0]));java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();try(java.io.InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>8388608)throw new java.io.IOException("Theme SWF too large");out.write(b,0,n);}}log("TEST06 theme SWF: "+out.size()+" байт");return new WebResourceResponse("application/x-shockwave-flash",null,new java.io.ByteArrayInputStream(out.toByteArray()));}catch(Exception e){log("TEST06 theme ошибка: "+e);return new WebResourceResponse("text/plain","UTF-8",502,"Controller error",null,new java.io.ByteArrayInputStream(new byte[0]));}finally{if(c!=null)c.disconnect();}
 }
 String relative=null;
 String[] prefixes={"/assets/ruffle/controls/","/assets/ruffle/images/","/setup/controls/","/setup/images/"};
 for(String prefix:prefixes)if(p.startsWith(prefix)){String dir=prefix.contains("/controls/")?"controls/":"images/";String file=p.substring(prefix.length());if(!file.matches("[A-Za-z0-9_-]+\\.(swf|png|jpg|jpeg|gif|xml|zip)"))return denied();relative=dir+file;break;}
 if(relative==null)return null;
 if(q!=null&&!q.matches("(ver|versionNum|nocache)=[A-Za-z0-9._-]{1,80}"))return denied();
 String ext=relative.substring(relative.lastIndexOf('.')+1);
 String mime=ext.equals("swf")?"application/x-shockwave-flash":ext.equals("png")?"image/png":ext.equals("gif")?"image/gif":ext.equals("jpg")||ext.equals("jpeg")?"image/jpeg":ext.equals("xml")?"application/xml":"application/zip";
 String remote=flashBase+relative+(q==null?"":"?"+q);
 log("Маршрут Crestron GET: "+relative+(q==null?"":"?"+q));
 java.net.HttpURLConnection c=null;
 try{
 c=(java.net.HttpURLConnection)new java.net.URL(remote).openConnection();c.setRequestMethod("GET");c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);
 int code=c.getResponseCode();log("Crestron HTTP "+code+" /setup/"+relative);
 if(code!=200)return new WebResourceResponse("text/plain","UTF-8",code>=400&&code<=599?code:502,"Controller response",null,new java.io.ByteArrayInputStream(new byte[0]));
 java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
 try(java.io.InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>8*1024*1024)throw new java.io.IOException("Лимит 8 МиБ");out.write(b,0,n);}}
 log("Crestron ресурс: "+relative+"; "+out.size()+" байт; "+mime);
 return new WebResourceResponse(mime,null,new java.io.ByteArrayInputStream(out.toByteArray()));
 }catch(Exception e){log("Crestron ресурс ошибка: "+relative+"; "+e.getMessage());return new WebResourceResponse("text/plain","UTF-8",502,"Controller error",null,new java.io.ByteArrayInputStream(new byte[0]));}
 finally{if(c!=null)c.disconnect();}
 }
 WebResourceResponse denied(){log("Crestron ресурс заблокирован");return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",null,new java.io.ByteArrayInputStream(new byte[0]));}
 void inspectZip(){
 String h=host.getText().toString().trim();String[] a=h.split("\\.");try{if(a.length!=4)throw new Exception();for(String p:a)if(!p.matches("[0-9]+")||Integer.parseInt(p)>255)throw new Exception();}catch(Exception e){log("ZIP: некорректный IPv4");return;}
 log("ZIP: чтение списка файлов; без распаковки содержимого на устройство");
 new Thread(()->{java.net.HttpURLConnection c=null;try{c=(java.net.HttpURLConnection)new java.net.URL("http://"+h+"/setup/Environment.zip").openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);int code=c.getResponseCode();if(code!=200)throw new java.io.IOException("HTTP "+code);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();try(java.io.InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>8*1024*1024)throw new java.io.IOException("Архив слишком большой");out.write(b,0,n);}}byte[] data=out.toByteArray();if(data.length<4||data[0]!=80||data[1]!=75)throw new java.io.IOException("Неверная ZIP сигнатура");log("ZIP получен: "+data.length+" байт");java.util.zip.ZipInputStream z=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data));java.util.zip.ZipEntry e;int count=0;long total=0;byte[] b=new byte[8192];while((e=z.getNextEntry())!=null){if(++count>300)throw new java.io.IOException("Более 300 записей");long size=0;int n;while((n=z.read(b))!=-1){size+=n;total+=n;if(total>16*1024*1024)throw new java.io.IOException("Лимит распаковки 16 МиБ");}String name=e.getName().replaceAll("[\\r\\n\\p{Cntrl}]","?");log("ZIP ["+count+"] "+name+"; "+size+" байт");z.closeEntry();}z.close();log("ZIP итог: "+count+" записей; "+total+" байт распакованных данных");}catch(Exception e){log("ZIP ошибка: "+e.getMessage());}finally{if(c!=null)c.disconnect();}}).start();
 }
 void probeConfig(){
 String h=host.getText().toString().trim();String[] parts=h.split("\\.");try{if(parts.length!=4)throw new Exception();for(String p:parts)if(!p.matches("[0-9]+")||Integer.parseInt(p)>255)throw new Exception();}catch(Exception e){log("Поиск: некорректный IPv4");return;}
 String[] paths={"/Environment.xml","/Environment.zip","/setup/Environment.xml","/setup/Environment.zip","/XPanel/Environment.xml","/XPanel/Environment.zip","/html/Environment.xml","/html/Environment.zip"};
 log("Поиск конфигурации: "+h+"; 8 GET, без команд");
 new Thread(()->{for(String p:paths){java.net.HttpURLConnection c=null;try{
 c=(java.net.HttpURLConnection)new java.net.URL("http://"+h+p).openConnection();c.setRequestMethod("GET");c.setInstanceFollowRedirects(false);c.setConnectTimeout(4000);c.setReadTimeout(4000);int code=c.getResponseCode();String detail="";if(code==200){byte[] b=new byte[512];int n=0;try(java.io.InputStream in=c.getInputStream()){while(n<b.length){int k=in.read(b,n,b.length-n);if(k<0)break;n+=k;}}boolean zip=p.endsWith(".zip");boolean valid=zip&&n>=4&&b[0]==0x50&&b[1]==0x4b&&((b[2]==3&&b[3]==4)||(b[2]==5&&b[3]==6)||(b[2]==7&&b[3]==8));String prefix=new String(b,0,n,java.nio.charset.StandardCharsets.UTF_8).replaceFirst("^\\uFEFF","").trim();boolean xml=!zip&&(prefix.startsWith("<?xml")||prefix.matches("(?s)^<[A-Za-z_][A-Za-z0-9_.:-]*(\\s|>|/).*"));detail="; "+(valid?"ZIP сигнатура подтверждена":xml?"похоже на XML":"формат не подтверждён");}
 String line="Поиск "+p+" HTTP "+code+"; тип="+c.getContentType()+"; размер="+c.getContentLengthLong()+detail;log(line);
 }catch(Exception e){log("Поиск "+p+" ошибка: "+e.getClass().getSimpleName());}finally{if(c!=null)c.disconnect();}}
 log("Поиск конфигурации завершён");}).start();
 }

 void probePorts(){
 String h=host.getText().toString().trim();String[] a=h.split("\\.");try{if(a.length!=4)throw new Exception();for(String p:a)if(!p.matches("[0-9]+")||Integer.parseInt(p)>255)throw new Exception();}catch(Exception e){log("TCP: некорректный IPv4");return;}
 log("TCP: только connect/close; без отправки и чтения данных");
 new Thread(()->{for(int port:new int[]{41794,41795}){long start=android.os.SystemClock.elapsedRealtime();try(java.net.Socket s=new java.net.Socket()){s.connect(new java.net.InetSocketAddress(h,port),3000);log("TCP "+port+": доступен; "+(android.os.SystemClock.elapsedRealtime()-start)+" мс");}catch(Exception e){log("TCP "+port+": "+e.getClass().getSimpleName()+"; "+(android.os.SystemClock.elapsedRealtime()-start)+" мс");}}}).start();
 }
 void diagnoseRuffle(){
 if(!flashMode||web.getUrl()==null||!web.getUrl().startsWith("https://appassets.androidplatform.net/assets/ruffle/")){log("Ruffle API: сначала запустите Flash");return;}
 String js="(()=>{const out=[];try{const api=window.RufflePlayer?.newest();out.push('Ruffle API: '+(api?'доступен':'не найден'));if(api){out.push('Ruffle version: '+String(api.version||'не указана'));out.push('createPlayer: '+typeof api.createPlayer);out.push('config socketProxy: '+JSON.stringify(window.RufflePlayer.config?.socketProxy||[]));}out.push('Flash SecureSocket: проверить по исходникам runtime; JS window.SecureSocket не является проверкой AVM2');}catch(e){out.push('Ruffle API error: '+String(e));}return out.join('\\n');})()";
 web.evaluateJavascript(js,result->{try{String decoded=new org.json.JSONArray("["+result+"]").optString(0,"Нет результата");for(String line:decoded.split("\\n"))log(line);}catch(Exception e){log("Ruffle API: "+result);}});
 }

 void probeSwf(){
 String base=web.getUrl(); if(base==null||origin.isEmpty()||!base.startsWith(origin+"/")){log("SWF: сначала откройте страницу контроллера");return;}
 new Thread(()->{java.net.HttpURLConnection c=null;String result;try{
 java.net.URL u=new java.net.URL(new java.net.URL(base),"container.swf?versionNum=2.08.05.00");
 if(!origin.equals(u.getProtocol()+"://"+u.getAuthority()))throw new Exception("Другой адрес запрещён");
 c=(java.net.HttpURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setRequestMethod("GET");int code=c.getResponseCode();
 String sig="";if(code==200){try(java.io.InputStream in=c.getInputStream()){byte[] b=new byte[3];int n=0,k;while(n<3&&(k=in.read(b,n,3-n))>0)n+=k;for(int i=0;i<n;i++)sig+=String.format(Locale.US,"%02X ",b[i]&255);}}
 result="SWF GET "+u.getPath()+" HTTP "+code+"; Content-Type="+c.getContentType()+"; Content-Length="+c.getHeaderField("Content-Length")+"; первые байты HEX="+sig;
 }catch(Exception e){result="SWF ошибка: "+e.getClass().getSimpleName()+" "+e.getMessage();}finally{if(c!=null)c.disconnect();}
 String line=result;runOnUiThread(()->log(line));
 }).start();
 }

 void exportSwf(){
 String h=host.getText().toString().trim();String[] a=h.split("\\.");try{if(a.length!=4)throw new Exception();for(String p:a)if(!p.matches("[0-9]+")||Integer.parseInt(p)>255)throw new Exception();}catch(Exception e){log("Экспорт SWF: некорректный IPv4");return;}
 exportHost=h;
 Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"XPanel-SWF-sources.zip");
 try{startActivityForResult(i,REQ_EXPORT_SWF);}catch(Exception e){log("Экспорт SWF: не удалось открыть выбор файла: "+e.getMessage());}
 }
 @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
 super.onActivityResult(requestCode,resultCode,data);
 if(requestCode!=REQ_EXPORT_SWF)return;
 if(resultCode!=RESULT_OK||data==null||data.getData()==null){log("Экспорт SWF отменён");return;}
 Uri dest=data.getData();String h=exportHost;
 log("Экспорт SWF: загружаю два исходных SWF только методом GET");
 new Thread(()->{
 java.net.HttpURLConnection c=null;
 try{
 java.io.ByteArrayOutputStream archive=new java.io.ByteArrayOutputStream();
 java.util.zip.ZipOutputStream z=new java.util.zip.ZipOutputStream(archive);
 String[][] files={{"container.swf","/setup/container.swf?versionNum=2.08.05.00"},{"BaseObjectsRSL.swf","/setup/controls/BaseObjectsRSL.swf?ver=2.08.05.00"}};
 for(String[] f:files){
  java.net.URL u=new java.net.URL("http://"+h+f[1]);c=(java.net.HttpURLConnection)u.openConnection();c.setRequestMethod("GET");c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(10000);
  int code=c.getResponseCode();if(code!=200)throw new java.io.IOException(f[0]+" HTTP "+code);
  java.io.ByteArrayOutputStream file=new java.io.ByteArrayOutputStream();
  try(java.io.InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(file.size()+n>8*1024*1024)throw new java.io.IOException(f[0]+" превышает 8 МиБ");file.write(b,0,n);}}
  finally{c.disconnect();c=null;}
  byte[] bytes=file.toByteArray();if(bytes.length<3||(bytes[0]!='F'&&bytes[0]!='C'&&bytes[0]!='Z'))throw new java.io.IOException(f[0]+": неверная сигнатура SWF");
  z.putNextEntry(new java.util.zip.ZipEntry(f[0]));z.write(bytes);z.closeEntry();log("Экспорт: "+f[0]+"; "+bytes.length+" байт");
 }
 z.close();
 try(java.io.OutputStream out=getContentResolver().openOutputStream(dest)){if(out==null)throw new java.io.IOException("Не удалось открыть выбранный файл");archive.writeTo(out);}
 log("Экспорт SWF завершён: архив содержит container.swf и BaseObjectsRSL.swf");
 }catch(Exception e){log("Экспорт SWF ошибка: "+e.getMessage());}
 finally{if(c!=null)c.disconnect();}
 }).start();
 }
 void diagnose(){
 if(!web.getSettings().getJavaScriptEnabled()){log("Диагностика DOM: сначала включите JavaScript и откройте страницу");return;}
 if(!web.getUrl().startsWith(origin+"/")||origin.isEmpty()){log("Диагностика DOM: нет открытой страницы контроллера");return;}
 String script="(()=>{const d=document, out=[]; const clip=(s,n=180)=>String(s||'').replace(/\\s+/g,' ').slice(0,n); const nodes=(q)=>Array.from(d.querySelectorAll(q)); out.push('DOM title='+d.title+'; HTML chars='+(d.documentElement?d.documentElement.outerHTML.length:0)); for(const q of ['script','iframe','object','embed','applet']){const a=nodes(q);out.push(q+' count='+a.length);a.slice(0,20).forEach((e,i)=>{const src=e.getAttribute('src')||e.getAttribute('data')||'';out.push(q+'['+i+'] type='+clip(e.getAttribute('type'))+' src='+clip(src)+' classid='+clip(e.getAttribute('classid'))+' size='+e.getBoundingClientRect().width+'x'+e.getBoundingClientRect().height);});} const all=nodes('body *');const vis=all.filter(e=>{const s=getComputedStyle(e),r=e.getBoundingClientRect();return s.display!=='none'&&s.visibility!=='hidden'&&r.width>0&&r.height>0;});out.push('body elements='+all.length+' visible='+vis.length);out.push('visible text='+clip(d.body?d.body.innerText:'',240));nodes('object param').slice(0,30).forEach((e,i)=>{const n=e.getAttribute('name')||'';const v=e.getAttribute('value')||'';if(/flashvars|movie|src|allowScriptAccess/i.test(n))out.push('param['+i+'] '+n+'='+clip(v));}); const resources=performance.getEntriesByType('resource').map(e=>{try{const u=new URL(e.name);return u.pathname+' '+e.initiatorType+' '+Math.round(e.transferSize||0)+'B';}catch(_){return '';}});out.push('resource entries='+resources.length);resources.slice(0,40).forEach(r=>out.push('resource '+r)); return out.join('\\n');})()";
 log("DOM диагностика (только чтение):");
 web.evaluateJavascript(script,result->{try{String decoded=new org.json.JSONArray("["+result+"]").optString(0,"Нет результата");for(String line:decoded.split("\\n"))log(line);}catch(Exception e){log("DOM результат: "+result);}});
 }
 WebResourceResponse patchedContainer(Uri u)throws Exception{
 java.net.HttpURLConnection c=(java.net.HttpURLConnection)new java.net.URL(flashBase+"container.swf?versionNum=2.08.05.00").openConnection();c.setConnectTimeout(5000);c.setReadTimeout(10000);byte[] src;try{if(c.getResponseCode()!=200)throw new java.io.IOException("HTTP "+c.getResponseCode());java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();try(java.io.InputStream in=c.getInputStream()){byte[] t=new byte[8192];int n;while((n=in.read(t))!=-1){if(b.size()+n>2_000_000)throw new java.io.IOException("size");b.write(t,0,n);}}src=b.toByteArray();}finally{c.disconnect();}
 if(src.length<9||src[0]!=67||src[1]!=87||src[2]!=83)throw new java.io.IOException("not CWS");java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();try(java.util.zip.InflaterInputStream in=new java.util.zip.InflaterInputStream(new java.io.ByteArrayInputStream(src,8,src.length-8))){byte[] t=new byte[8192];int n;while((n=in.read(t))!=-1){if(raw.size()+n>2_000_000)throw new java.io.IOException("expanded size");raw.write(t,0,n);}}
 byte[] d=raw.toByteArray();int off=382971;if(d.length!=863219||d[off]!=0x60||(d[off+1]&255)!=0xd6||d[off+2]!=0x3a)throw new java.io.IOException("original bytes mismatch");int second=off-1182;if(d[second]!=0x60||(d[second+1]&255)!=0xd6||d[second+2]!=0x3a)throw new java.io.IOException("second reference mismatch");d[off+1]=5;d[off+2]=2;d[second+1]=5;d[second+2]=2;java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();out.write(src,0,8);try(java.util.zip.DeflaterOutputStream z=new java.util.zip.DeflaterOutputStream(out)){z.write(d);}runOnUiThread(()->log("TEST06: 2 ссылки SecureSocket заменены на Object; только просмотр, результат неизвестен"));return new WebResourceResponse("application/x-shockwave-flash",null,new java.io.ByteArrayInputStream(out.toByteArray()));
 }
 void startFlash(){String h=host.getText().toString().trim();String[] a=h.split("\\.");try{if(a.length!=4)throw new Exception();for(String x:a)if(Integer.parseInt(x)<0||Integer.parseInt(x)>255)throw new Exception();}catch(Exception e){log("Flash: некорректный IPv4");return;}origin="http://"+h;flashBase=origin+"/setup/";flashMode=true;web.stopLoading();web.getSettings().setJavaScriptEnabled(true);web.getSettings().setDomStorageEnabled(false);web.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);web.loadUrl("https://appassets.androidplatform.net/assets/ruffle/player.html");log("Flash: локальный Ruffle; SWF "+flashBase+"container.swf; тест TEST06; команды не включены");}
 void open(){flashMode=false;String h=host.getText().toString().trim();String p=path.getText().toString().trim();if(!h.matches("[0-9.]+")||!h.contains(".")||p.contains("?")||p.contains("#")||p.contains("@")||p.contains("\\")||p.contains(":")){log("Введите IPv4 и обычный путь без параметров");return;}String[] a=h.split("\\.");if(a.length!=4){log("Некорректный IPv4");return;}try{for(String x:a)if(Integer.parseInt(x)>255||Integer.parseInt(x)<0)throw new Exception();}catch(Exception e){log("Некорректный IPv4");return;}if(!p.startsWith("/"))p="/"+p;origin="http://"+h;web.loadUrl(origin+p);log("Запрос GET: "+origin+p);}
 @Override public void onBackPressed(){if(web.canGoBack())web.goBack();else super.onBackPressed();}
}
