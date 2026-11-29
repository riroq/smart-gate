package pl.smartgate.ak52;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import java.security.KeyStore;
import java.nio.charset.StandardCharsets;

final class Vault {
    private static final String ALIAS="smart_gate_credentials_v1";
    private final SharedPreferences prefs;
    static final class Credentials {
        final String base,id,token;
        Credentials(String b,String i,String t){base=b;id=i;token=t;}
    }
    Vault(Context c){prefs=c.getSharedPreferences("smart_gate",Context.MODE_PRIVATE);}
    private KeyStore store() throws Exception {KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;}
    private SecretKey key(boolean create) throws Exception {
        KeyStore ks=store();java.security.Key k=ks.getKey(ALIAS,null);
        if(k instanceof SecretKey)return (SecretKey)k;
        if(!create)throw new IllegalStateException("Brak klucza");
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return kg.generateKey();
    }
    private static final Object LOCK=new Object();
    boolean has(){return prefs.contains("sealed");}
    void save(Credentials c) throws Exception { synchronized(LOCK){
        if(!c.id.matches("[a-f0-9]{32}")||c.token.isEmpty()||c.token.length()>100)throw new IllegalArgumentException("Invalid credentials");
        JSONObject obj=new JSONObject().put("base",Api.base(c.base)).put("id",c.id).put("token",c.token);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] enc=cipher.doFinal(obj.toString().getBytes(StandardCharsets.UTF_8));
        if(!prefs.edit().putString("sealed",Base64.encodeToString(enc,Base64.NO_WRAP)).putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).commit())throw new IllegalStateException("Nie udało się zapisać parowania");
    }}
    Credentials load() throws Exception { synchronized(LOCK){
        if(!has())return null;
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(prefs.getString("iv",""),Base64.NO_WRAP)));
        JSONObject o=new JSONObject(new String(cipher.doFinal(Base64.decode(prefs.getString("sealed",""),Base64.NO_WRAP)),StandardCharsets.UTF_8));
        return new Credentials(Api.base(o.getString("base")),o.getString("id"),o.getString("token"));
    }}
    void clear() throws Exception { synchronized(LOCK){
        if(!prefs.edit().clear().commit())throw new IllegalStateException("Nie udało się usunąć parowania");
        store().deleteEntry(ALIAS);
    }}
    boolean matches(Credentials expected) throws Exception { synchronized(LOCK){
        Credentials c=load();return c!=null&&c.id.equals(expected.id)&&c.token.equals(expected.token)&&c.base.equals(expected.base);
    }}
    boolean invalidate(Credentials expected) throws Exception { synchronized(LOCK){
        if(!matches(expected))return false;
        if(!prefs.edit().remove("sealed").remove("iv").commit())throw new IllegalStateException("Nie udało się usunąć parowania");
        return true;
    }}
    String car(){return prefs.getString("car","");}
    void car(String mac){if(!prefs.edit().putString("car",mac).commit())throw new IllegalStateException("Nie udało się zapisać samochodu");}
}
