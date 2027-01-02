package com.vitor.listacompras;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.net.Uri;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Scanner;

import org.json.JSONArray;
import org.json.JSONException;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        WebView web = new WebView(this);
        web.setBackgroundColor(Color.rgb(3, 9, 22));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Ponte(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest pedido) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, pedido.getUrl()));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(MainActivity.this, "Nenhum app para abrir", Toast.LENGTH_SHORT).show();
                }
                return true;
            }
        });
        setContentView(web);
        try (InputStream in = getAssets().open("index.html");
             Scanner s = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            web.loadDataWithBaseURL("https://lista.app/", s.next(), "text/html", "UTF-8", null);
        } catch (IOException e) {
            Toast.makeText(this, "Erro ao abrir o app", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        RoboEnvio.cancelar();
    }

    private void avisar(String texto) {
        runOnUiThread(() -> Toast.makeText(this, texto, Toast.LENGTH_LONG).show());
    }

    private boolean abrirWhats(Intent envio) {
        for (String pacote : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
            try {
                envio.setPackage(pacote);
                startActivity(envio);
                return true;
            } catch (ActivityNotFoundException e) {
                // tenta o próximo
            }
        }
        Toast.makeText(this, "WhatsApp não encontrado", Toast.LENGTH_LONG).show();
        return false;
    }

    private boolean roboAtivo() {
        String ativos = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return ativos != null && ativos.contains(getPackageName() + "/");
    }

    /** Funções que a tela (index.html) pode chamar. */
    private class Ponte {
        @JavascriptInterface
        public void enviarImagens(String json) {
            try {
                JSONArray imagens = new JSONArray(json);
                File pasta = new File(getCacheDir(), "cartoes");
                pasta.mkdirs();
                ArrayList<Uri> uris = new ArrayList<>();
                for (int i = 0; i < imagens.length(); i++) {
                    try (FileOutputStream saida = new FileOutputStream(new File(pasta, i + ".png"))) {
                        saida.write(Base64.decode(imagens.getString(i), Base64.DEFAULT));
                    }
                    uris.add(Uri.parse("content://com.vitor.listacompras.cartoes/" + i + ".png"));
                }
                if (uris.isEmpty()) return;
                Intent envio = new Intent(Intent.ACTION_SEND_MULTIPLE);
                envio.setType("image/png");
                envio.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                ClipData clip = ClipData.newRawUri("cartoes", uris.get(0));
                for (int i = 1; i < uris.size(); i++) clip.addItem(new ClipData.Item(uris.get(i)));
                envio.setClipData(clip);
                envio.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> abrirWhats(envio));
            } catch (JSONException | IOException e) {
                avisar("Não foi possível criar as imagens");
            }
        }

        @JavascriptInterface
        public void enviarRobo(String json) {
            try {
                JSONArray lista = new JSONArray(json);
                ArrayList<String> mensagens = new ArrayList<>();
                for (int i = 0; i < lista.length(); i++) mensagens.add(lista.getString(i));
                if (mensagens.isEmpty()) return;
                runOnUiThread(() -> {
                    if (!roboAtivo()) {
                        avisar("Ative a permissão em Ajustes antes de usar o robô");
                        return;
                    }
                    Intent envio = new Intent(Intent.ACTION_SEND);
                    envio.setType("text/plain");
                    envio.putExtra(Intent.EXTRA_TEXT, mensagens.get(0));
                    RoboEnvio.preparar(mensagens);
                    if (!abrirWhats(envio)) RoboEnvio.cancelar();
                });
            } catch (JSONException e) {
                avisar("Não foi possível preparar o envio");
            }
        }

        @JavascriptInterface
        public void abrirAcessibilidade() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
    }
}
