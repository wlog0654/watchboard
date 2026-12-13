package dev.watchboard.app;

import android.accessibilityservice.AccessibilityService;
import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.accessibility.*;
import android.widget.*;
import java.util.*;
import java.text.SimpleDateFormat;

public final class ReplyWatch extends AccessibilityService {
    private static final String CHAT_PACKAGE = BoardConfig.CHAT_PACKAGE;
    private static final String TITLE = BoardConfig.CHAT_TITLE;
    private static ReplyWatch live;
    private final Handler h=new Handler(Looper.getMainLooper());
    private SharedPreferences p;
    private LinearLayout board;
    private TextView stock,detail,rate,statusLine,preview,health;
    private long opened, lastMove;
    private boolean watching, pending;
    private int misses;
    private byte[] candidate;
    private long since;
    private static String now(){return new SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date());}
    static void hideBoard(){if(live!=null)live.close();}
    static String summary(SharedPreferences p){
        if(live==null)return "聊天 · 监听服务未连接";
        return "聊天 · "+p.getString("chatState","等待接入");
    }
    static void toggle(Activity a,SharedPreferences p){
        boolean on=!p.getBoolean("watchChat",false);
        p.edit().putBoolean("watchChat",on).apply();
        if(!on){hideBoard(); if(live!=null)live.previous=null;}
        else if(live==null)a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        else openIfReady(a,p);
    }
    static void showReply(MainActivity a,SharedPreferences p){
        if(live==null){a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));return;}
        new AlertDialog.Builder(a).setTitle(summary(p)).setMessage("只比较可见消息的内容。请在聊天应用中查看原文。")
            .setPositiveButton("知道了",(d,w)->p.edit().putBoolean("chatUnread",false).apply()).show();
    }
    static void openIfReady(Activity a,SharedPreferences p){
        if(!BoardConfig.CHAT||live==null||!p.getBoolean("watchChat",false)||!p.getBoolean("enabled",false)
                || !a.hasWindowFocus()||live.watching)return;
        live.watching=true;
        p.edit().putBoolean("boardActive",true).apply();
        live.opened=SystemClock.elapsedRealtime();
        live.misses=0;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(BoardConfig.CHAT_URL)).setPackage(CHAT_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            live.schedule(1100);
        }catch(RuntimeException e){live.close();p.edit().putString("chatState","无法打开聊天应用").apply();}
    }
    @Override protected void onServiceConnected(){
        live=this;
        p=getSharedPreferences("monitor",MODE_PRIVATE);
        p.edit().putLong("watchConnected",System.currentTimeMillis()).apply();
        if(p.getBoolean("boardActive",false)&&p.getBoolean("watchChat",false)){
            watching=true;
            opened=SystemClock.elapsedRealtime();
            schedule(1000);
        }
    }
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){release();live=null;super.onDestroy();}
    private void close(){
        if(p!=null)p.edit().putBoolean("boardActive",false).apply();
        release();
    }
    private void release(){
        watching=false;
        pending=false;
        h.removeCallbacksAndMessages(null);
        if(board!=null){getSystemService(WindowManager.class).removeView(board);board=null;}
        candidate=null;
    }
    private void back(){
        close();
        startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(p==null||!CHAT_PACKAGE.contentEquals(String.valueOf(e.getPackageName()))||!p.getBoolean("watchChat",false)
                ||!p.getBoolean("enabled",false))return;
        if(watching && !pending)schedule(250);
    }
    private final Runnable tick=()->{
        pending=false;
        if(!watching)return;
        try{scan();}catch(RuntimeException ex){
            android.util.Log.w("ReplyWatch","read failed");
            if(++misses>=3)back();
        }
        if(watching)schedule(3000);
    };
    private void schedule(long delay){
        pending=delay<3000;
        h.removeCallbacks(tick);
        h.postDelayed(tick,delay);
    }
    private static class Chat {
        boolean title,menu,connecting;
        String latest="";
        int bottom=-1;
        void visit(AccessibilityNodeInfo n){
            if(n==null)return;
            String text=String.valueOf(n.getText()), desc=String.valueOf(n.getContentDescription());
            if(TITLE.equals(text)&&"android.widget.TextView".contentEquals(n.getClassName()))title=true;
            if(desc.equals(BoardConfig.CHAT_MARKER))menu=true;
            if(text.matches("^(连接中|正在连接|正在更新|等待网络|Connecting|Updating|Waiting for network).*"))connecting=true;
            if(text.contains(BoardConfig.INCOMING)){
                Rect b=new Rect(); n.getBoundsInScreen(b);
                if(b.bottom>bottom && n.isVisibleToUser()){latest=text;bottom=b.bottom;}
            }
            for(int i=0;i<n.getChildCount();i++)visit(n.getChild(i));
        }
    }
    private void scan(){
        if(!p.getBoolean("enabled",false)||!p.getBoolean("watchChat",false)){back();return;}
        AccessibilityNodeInfo root=getRootInActiveWindow();
        boolean targetApp=root!=null&&CHAT_PACKAGE.equals(String.valueOf(root.getPackageName()));
        Chat chat=new Chat();
        if(targetApp && !root.findAccessibilityNodeInfosByText(TITLE).isEmpty())chat.visit(root);
        long time=SystemClock.elapsedRealtime();
        if(!chat.title||!chat.menu){
            if (board != null && !targetApp) { close(); return; }
            if(board==null&&time-opened<12000)return;
            if(++misses<3)return;
            close();
            return;
        }
        misses=0;
        if(board==null)createBoard();
        String msg=chat.latest;
        byte[] fingerprint = digest(msg);
        if (!Arrays.equals(fingerprint, candidate)) {
            candidate = fingerprint;
            since = time;
            h.postDelayed(()->{if(watching)schedule(0);},800);
        }
        if(!msg.isEmpty()&&time-since>700&&!chat.connecting)record(fingerprint);
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        NetworkCapabilities cap=cm.getNetworkCapabilities(cm.getActiveNetwork());
        String warning=cap==null?"网络断开":chat.connecting?"聊天应用 连接中":
            msg.isEmpty()?"未读到回复":"";
        render(warning);
    }
    // Only keep a digest for this session. Chat text is never persisted.
    private byte[] previous;
    private static byte[] digest(String text) {
        try {
            return java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private void record(byte[] digest) {
        if (Arrays.equals(previous, digest)) return;
        boolean changed = previous != null;
        previous = digest;
        p.edit().putString("chatState", changed ? "内容变化 " + now() : "已建立基线")
                .putBoolean("chatUnread", changed).apply();
    }
    private TextView line(int sp,int color,boolean bold){
        TextView v=new TextView(this);
        v.setTextSize(sp);v.setTextColor(color);v.setGravity(Gravity.CENTER);v.setSingleLine();
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        board.addView(v,new LinearLayout.LayoutParams(-1,-2));
        return v;
    }
    private void createBoard(){
        board=new LinearLayout(this);board.setBackgroundColor(Color.BLACK);
        board.setOrientation(LinearLayout.VERTICAL);board.setGravity(Gravity.CENTER);
        board.setOnClickListener(v->back());
        stock=line(32,0xffc0c5c2,true);detail=line(14,0xff858e89,false);
        rate=line(42,0xffe1e5e2,true);statusLine=line(23,0xff98cfc3,true);
        statusLine.setHeight(Math.round(40*getResources().getDisplayMetrics().density));
        statusLine.setAutoSizeTextTypeUniformWithConfiguration(14,23,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        preview=line(16,0xffbbc5ca,false);health=line(13,0xff858e89,false);
        WindowManager.LayoutParams w=new WindowManager.LayoutParams(-1,-1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            |WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.OPAQUE);
        w.screenBrightness=.08f;
        w.screenOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR;
        w.setTitle("聊天回复看板");
        getSystemService(WindowManager.class).addView(board,w);
    }
    private void render(String warning){
        String s=p.getString("status","查询中");
        stock.setText(s.contains("缺货")?"等待补货":s.contains("有货")?"商品有货":"库存重试中");
        detail.setText(s);
        boolean stale=System.currentTimeMillis()-p.getLong(RateSampler.UPDATED,0)>60000||p.getBoolean(RateSampler.FAILED,false);
        rate.setText(p.contains(RateSampler.VALUE)?String.format(Locale.ROOT,"通过率 %.1f%%",p.getFloat(RateSampler.VALUE,0))+(stale?" *":""):"通过率 —");
        statusLine.setText(summary(p));
        statusLine.setTextColor(p.getBoolean("chatUnread", false) ? 0xff6df6b5 : 0xffa3b3c9);
        preview.setText("仅显示状态 · 请在原应用中查看内容");
        health.setTextColor(warning.isEmpty()?0xff858e89:0xffedba76);
        health.setText((warning.isEmpty()?"聊天已打开":warning)+" · "+now()+(stale?" · 通过率未更新":"")+" · 点按返回");
        long phase=SystemClock.elapsedRealtime()/60000;
        if(phase!=lastMove){
            lastMove=phase;
            board.setPadding(48+(int)(phase%3)*12,(int)(phase%5)*14,60,28);
        }
    }
}
