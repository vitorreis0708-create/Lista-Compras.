package com.vitor.listacompras;

import android.accessibilityservice.AccessibilityService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Envia uma fila de mensagens na conversa que o usuário escolher. Parado enquanto não há fila. */
public class RoboEnvio extends AccessibilityService {
    private static final List<String> fila = new ArrayList<>();
    private static int atual;
    private static long ultimoAvanco;
    private static String contato;

    private final Handler handler = new Handler(Looper.getMainLooper());

    static synchronized void preparar(List<String> mensagens) {
        fila.clear();
        fila.addAll(mensagens);
        atual = 0;
        contato = null;
        ultimoAvanco = SystemClock.elapsedRealtime();
    }

    static synchronized void cancelar() { fila.clear(); }

    private final Runnable passo = new Runnable() {
        @Override public void run() {
            avancar();
            handler.postDelayed(this, 900);
        }
    };

    @Override protected void onServiceConnected() {
        handler.removeCallbacks(passo);
        handler.post(passo);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { cancelar(); }

    @Override public void onDestroy() {
        handler.removeCallbacks(passo);
        cancelar();
        super.onDestroy();
    }

    private void avancar() {
        synchronized (RoboEnvio.class) {
            if (fila.isEmpty()) return;
            if (SystemClock.elapsedRealtime() - ultimoAvanco > 60000) {
                parar("Envio interrompido (" + atual + " de " + fila.size() + " enviadas)");
                return;
            }
            AccessibilityNodeInfo raiz = getRootInActiveWindow();
            String pacote = raiz == null || raiz.getPackageName() == null ? "" : raiz.getPackageName().toString();
            boolean noWhats = pacote.equals("com.whatsapp") || pacote.equals("com.whatsapp.w4b");
            if (!noWhats) {
                if (atual > 0) parar("Você saiu do WhatsApp. Envio interrompido");
                return;
            }
            AccessibilityNodeInfo campo = achar(raiz, pacote + ":id/entry");
            AccessibilityNodeInfo nome = achar(raiz, pacote + ":id/conversation_contact_name");
            if (campo == null || nome == null || nome.getText() == null) return;
            String conversa = nome.getText().toString();
            if (contato != null && !contato.equals(conversa)) {
                parar("A conversa mudou. Envio interrompido");
                return;
            }
            String escrito = campo.getText() == null ? "" : campo.getText().toString();
            String mensagem = fila.get(atual);
            if (escrito.equals(mensagem)) {
                AccessibilityNodeInfo enviar = achar(raiz, pacote + ":id/send");
                if (enviar != null && enviar.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    contato = conversa;
                    atual++;
                    ultimoAvanco = SystemClock.elapsedRealtime();
                    if (atual >= fila.size()) parar("Envio concluído");
                }
            } else if (atual > 0) {
                Bundle texto = new Bundle();
                texto.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, mensagem);
                campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, texto);
            }
        }
    }

    private static AccessibilityNodeInfo achar(AccessibilityNodeInfo raiz, String id) {
        List<AccessibilityNodeInfo> nos = raiz.findAccessibilityNodeInfosByViewId(id);
        return nos.isEmpty() ? null : nos.get(0);
    }

    private void parar(String aviso) {
        fila.clear();
        Toast.makeText(this, aviso, Toast.LENGTH_LONG).show();
    }
}
