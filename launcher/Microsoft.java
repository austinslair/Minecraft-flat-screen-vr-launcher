package dev.voxyquest.runtime;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Personal Microsoft accounts. No passwords, browser cookies or client secrets. */
final class Microsoft {
    private static final String APP = "d17a73a2-707c-40f5-8c90-d3eda0956f10";
    private static final String AUTH = "https://login.microsoftonline.com/consumers/oauth2/v2.0/";
    private static final String SERVICES = "https://api.minecraftservices.com/";
    private static final String SCOPE = "XboxLive.signin offline_access";
    private static final String ALIAS = "voxy.refresh";
    private final SharedPreferences store;
    Microsoft(Context context) {
        store=context.getSharedPreferences("account",Context.MODE_PRIVATE);
    }

    static final class Player {
        final String name, id, token;
        final long expiry;
        Player(JSONObject profile,String access,long seconds) throws Exception {
            id=profile.getString("id").replace("-","");
            name=profile.getString("name");
            if(!id.matches("[0-9a-fA-F]{32}") || name.isEmpty() || access.isEmpty() || seconds<1)
                throw new IOException("Invalid Minecraft profile");
            token=access;
            expiry=SystemClock.elapsedRealtime()+seconds*1000L;
        }
        boolean active(){return SystemClock.elapsedRealtime()+120000L<expiry;}
    }
    static final class Problem extends Exception {
        Problem(String message){super(message);}
    }
    interface Prompt { void show(String code,String address); }

    boolean remembered(){return store.contains("refresh");}
    synchronized void forget(){store.edit().clear().commit();}

    private SecretKey key() throws Exception {
        KeyStore vault=KeyStore.getInstance("AndroidKeyStore");
        vault.load(null);
        if(vault.containsAlias(ALIAS)) return (SecretKey)vault.getKey(ALIAS,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return gen.generateKey();
    }
    private synchronized void save(String refresh) throws Exception {
        if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
        if(refresh.isEmpty()) return;
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key());
        byte[] data=cipher.doFinal(refresh.getBytes(StandardCharsets.UTF_8));
        if(!store.edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .putString("refresh",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
            throw new Problem("Could not save this account on the device.");
    }
    private String load() throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(store.getString("iv",""),0)));
        return new String(cipher.doFinal(Base64.decode(store.getString("refresh",""),0)),StandardCharsets.UTF_8);
    }

    private static JSONObject request(String url,String body,String token) throws Exception {
        if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
        HttpsURLConnection conn=(HttpsURLConnection)new URL(url).openConnection();
        try {
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("Accept","application/json");
            if(token!=null) conn.setRequestProperty("Authorization","Bearer "+token);
            if(body!=null) {
                conn.setDoOutput(true);
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type",body.startsWith("{")?"application/json":"application/x-www-form-urlencoded");
                try(OutputStream stream=conn.getOutputStream()){stream.write(body.getBytes(StandardCharsets.UTF_8));}
            }
            int status=conn.getResponseCode();
            boolean success=status>=200 && status<300;
            InputStream input=success?conn.getInputStream():conn.getErrorStream();
            StringBuilder value=new StringBuilder();
            if(input!=null) try(Reader r=new InputStreamReader(input,StandardCharsets.UTF_8)){
                char[] buf=new char[2048];
                for(int n;(n=r.read(buf))!=-1;){
                    if(value.length()+n>1048576) throw new IOException();
                    value.append(buf,0,n);
                }
            }
            if(!success && url.endsWith("minecraft/profile") && status==404)
                throw new Problem("No Minecraft Java profile found. Check your account and Java Edition access.");
            JSONObject result=new JSONObject();
            if(value.length()>0) try{result=new JSONObject(value.toString());}
                catch(JSONException malformed){if(success) throw malformed;}
            if(success) return result;
            if(url.startsWith(AUTH) && result.has("error")) return result;
            long xerr=result.optLong("XErr",0);
            if(xerr==2148916233L) throw new Problem("Set up your Xbox profile with Microsoft first.");
            if(xerr==2148916238L) throw new Problem("Microsoft requires family approval for this Xbox account.");
            if(status==429) throw new Problem("Too many requests. Wait a few minutes before retrying.");
            throw new Problem((url.startsWith(SERVICES)?"Minecraft":url.startsWith(AUTH)?"Microsoft":"Xbox")
                +" sign-in failed (HTTP "+status+").");
        } finally {conn.disconnect();}
    }
    private static JSONObject form(String endpoint,String... fields) throws Exception {
        StringBuilder body=new StringBuilder("client_id="+APP);
        for(int i=0;i<fields.length;i+=2)
            body.append('&').append(fields[i]).append('=').append(URLEncoder.encode(fields[i+1],"UTF-8"));
        return request(AUTH+endpoint,body.toString(),null);
    }
    Player login(Prompt prompt) throws Exception {
        JSONObject device=form("devicecode","scope",SCOPE);
        if(device.has("error")) throw new Problem("Microsoft could not start device sign-in. Check the app registration.");
        String code=device.getString("device_code");
        long interval=Math.max(5,device.optInt("interval",5))*1000L;
        long end=SystemClock.elapsedRealtime()+device.getLong("expires_in")*1000L;
        URI link=URI.create(device.getString("verification_uri"));
        if(!"https".equalsIgnoreCase(link.getScheme()) ||
           !("www.microsoft.com".equalsIgnoreCase(link.getHost()) ||
             "microsoft.com".equalsIgnoreCase(link.getHost()) ||
             "login.microsoftonline.com".equalsIgnoreCase(link.getHost())))
            throw new Problem("Microsoft returned an unexpected sign-in address.");
        prompt.show(device.getString("user_code"),link.toASCIIString());
        while(SystemClock.elapsedRealtime()+interval<end){
            Thread.sleep(interval);
            JSONObject response=form("token","grant_type","urn:ietf:params:oauth:grant-type:device_code","device_code",code);
            String error=response.optString("error","");
            if("authorization_pending".equals(error)) continue;
            if("slow_down".equals(error)){interval+=5000;continue;}
            if("expired_token".equals(error)) break;
            if(!error.isEmpty()) throw new Problem("Microsoft sign-in was declined or stopped.");
            return profile(response);
        }
        throw new Problem("Code expired. Sign in again for a new code.");
    }
    Player restore() throws Exception {
        String refresh;
        try{refresh=load();}catch(Exception e){forget();throw new Problem("Sign in again to reconnect this device.");}
        JSONObject auth=form("token","grant_type","refresh_token","refresh_token",refresh,"scope",SCOPE);
        if(auth.has("error")){
            if("invalid_grant".equals(auth.optString("error"))) forget();
            throw new Problem("Microsoft could not renew your session. Retry or sign in again.");
        }
        return profile(auth);
    }
    private static JSONObject xbox(String endpoint,String audience,JSONObject properties) throws Exception {
        JSONObject data=new JSONObject().put("Properties",properties).put("RelyingParty",audience).put("TokenType","JWT");
        return request("https://"+endpoint,data.toString(),null);
    }
    private Player profile(JSONObject auth) throws Exception {
        JSONObject user=xbox("user.auth.xboxlive.com/user/authenticate","http://auth.xboxlive.com",
            new JSONObject().put("AuthMethod","RPS").put("SiteName","user.auth.xboxlive.com")
                .put("RpsTicket","d="+auth.getString("access_token")));
        JSONObject xsts=xbox("xsts.auth.xboxlive.com/xsts/authorize","rp://api.minecraftservices.com/",
            new JSONObject().put("SandboxId","RETAIL").put("UserTokens",new JSONArray().put(user.getString("Token"))));
        String hash=xsts.getJSONObject("DisplayClaims").getJSONArray("xui").getJSONObject(0).getString("uhs");
        JSONObject login=request(SERVICES+"authentication/login_with_xbox",
            new JSONObject().put("identityToken","XBL3.0 x="+hash+";"+xsts.getString("Token")).toString(),null);
        String token=login.getString("access_token");
        JSONObject entitlements=request(SERVICES+"entitlements/mcstore",null,token);
        JSONArray items=entitlements.getJSONArray("items");
        boolean owns=false;
        for(int i=0;i<items.length();i++){
            String name=items.getJSONObject(i).optString("name");
            owns|="game_minecraft".equals(name)||"product_minecraft".equals(name);
        }
        if(!owns) throw new Problem("Minecraft Java Edition access was not found on this account.");
        Player player=new Player(request(SERVICES+"minecraft/profile",null,token),token,login.getLong("expires_in"));
        save(auth.optString("refresh_token",""));
        return player;
    }
}
