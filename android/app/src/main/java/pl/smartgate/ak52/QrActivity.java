package pl.smartgate.ak52;

import android.Manifest;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.EnumMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local QR decoder; no images or code contents are uploaded. */
public final class QrActivity extends ComponentActivity {
    private final ExecutorService analysis=Executors.newSingleThreadExecutor();
    private final AtomicBoolean finished=new AtomicBoolean(false);
    private ProcessCameraProvider provider;
    private PreviewView preview;
    private final MultiFormatReader reader=new MultiFormatReader();

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        try{
            if(!Permissions.granted(this,Manifest.permission.CAMERA)){fail("Brak uprawnienia do aparatu.");return;}
            LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff071723);
            TextView hint=new TextView(this);hint.setTextColor(Color.WHITE);hint.setTextSize(18);hint.setGravity(Gravity.CENTER);hint.setPadding(16,24,16,24);hint.setText("Skieruj aparat na kod QR Smart Gate");
            root.addView(hint,new LinearLayout.LayoutParams(-1,-2));
            preview=new PreviewView(this);preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
            preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
            Button cancel=new Button(this);cancel.setText("Anuluj");cancel.setOnClickListener(v->finish());root.addView(cancel);
            setContentView(root);
            EnumMap<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.POSSIBLE_FORMATS,Collections.singletonList(BarcodeFormat.QR_CODE));hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);reader.setHints(hints);
            ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
            future.addListener(()->{
                if(isFinishing()||isDestroyed())return;
                try{
                    provider=future.get();
                    CameraSelector selector=provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)?CameraSelector.DEFAULT_BACK_CAMERA:CameraSelector.DEFAULT_FRONT_CAMERA;
                    if(!provider.hasCamera(selector)){fail("Brak dostępnego aparatu.");return;}
                    Preview p=new Preview.Builder().build();p.setSurfaceProvider(preview.getSurfaceProvider());
                    ImageAnalysis a=new ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();
                    a.setAnalyzer(analysis,this::decode);
                    provider.bindToLifecycle(this,selector,p,a);
                }catch(Exception|LinkageError e){Log.w("SmartGateQR","Camera setup failed",e);fail("Nie można uruchomić aparatu. Sprawdź uprawnienia lub użyj kodu ręcznego.");}
            },ContextCompat.getMainExecutor(this));
        }catch(Exception|LinkageError e){Log.w("SmartGateQR","Scanner setup failed",e);fail("Nie można uruchomić skanera. Użyj kodu ręcznego.");}
    }
    private void decode(ImageProxy image){
        try{
            if(finished.get())return;
            int w=image.getWidth(),h=image.getHeight();
            if(w<=0||h<=0||w>4096||h>4096)return;
            ImageProxy.PlaneProxy p=image.getPlanes()[0];ByteBuffer buf=p.getBuffer().duplicate();
            int row=p.getRowStride(),pixel=p.getPixelStride(),base=buf.position();
            if(row<=0||pixel<=0||(long)base+(long)(h-1)*row+(long)(w-1)*pixel>=buf.limit())return;
            byte[] y=new byte[w*h];
            if(pixel==1){for(int i=0;i<h;i++){buf.position(base+i*row);buf.get(y,i*w,w);}}
            else{for(int i=0;i<h;i++)for(int j=0;j<w;j++)y[i*w+j]=buf.get(base+i*row+j*pixel);}
            PlanarYUVLuminanceSource source=new PlanarYUVLuminanceSource(y,w,h,0,0,w,h,false);
            Result r=reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(source)));
            String value=r.getText();
            if(value!=null&&value.length()<=2048&&finished.compareAndSet(false,true))runOnUiThread(()->{if(!isFinishing()){setResult(RESULT_OK,new Intent().putExtra("qr",value));finish();}});
        }catch(ReaderException ignored){}catch(RuntimeException e){Log.w("SmartGateQR","Frame decode failed",e);}
        finally{reader.reset();image.close();}
    }
    private void fail(String message){if(finished.compareAndSet(false,true)){setResult(RESULT_CANCELED,new Intent().putExtra("error",message));finish();}}
    @Override protected void onDestroy(){finished.set(true);if(provider!=null)try{provider.unbindAll();}catch(Exception ignored){}analysis.shutdown();super.onDestroy();}
}
