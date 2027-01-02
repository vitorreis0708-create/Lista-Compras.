package com.vitor.listacompras;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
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
    private static int tentativas;
    private static long foraDesde;
    private static String etapa = "";
    private static String relatorio;
    private static boolean ligado;

    private final Handler handler = new Handler(Looper.getMainLooper());

    static synchronized void preparar(List<String> mensagens) {
        fila.clear();
        fila.addAll(mensagens);
        atual = 0;
        contato = null;
        tentativas = 0;
        foraDesde = 0;
        etapa = "esperando a conversa abrir";
        ultimoAvanco = SystemClock.elapsedRealtime();
    }

    static synchronized void cancelar() { fila.clear(); }

    /** Resultado do último envio, para o app mostrar quando você voltar. */
    static synchronized String encerrar() {
        if (!fila.isEmpty()) {
            relatorio = "Enviadas " + atual + " de " + fila.size() + ". Última etapa: " + etapa
                    + (ligado ? "" : " (o serviço não está rodando)");
            fila.clear();
        }
        String r = relatorio;
        relatorio = null;
        return r;
    }

    private final Runnable passo = new Runnable() {
        @Override public void run() {
            avancar();
            handler.postDelayed(this, 900);
        }
    };

    @Override protected void onServiceConnected() {
        ligado = true;
        handler.removeCallbacks(passo);
        handler.post(passo);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        handler.removeCallbacks(passo);
        ligado = false;
        super.onDestroy();
    }

    private void avancar() {
        synchronized (RoboEnvio.class) {
            if (fila.isEmpty()) return;
            if (SystemClock.elapsedRealtime() - ultimoAvanco > 60000) {
                parar("Parou em " + atual + " de " + fila.size() + ": " + etapa);
                return;
            }
            AccessibilityNodeInfo raiz = getRootInActiveWindow();
            String pacote = raiz == null || raiz.getPackageName() == null ? "" : raiz.getPackageName().toString();
            boolean noWhats = pacote.equals("com.whatsapp") || pacote.equals("com.whatsapp.w4b");
            if (!noWhats) {
                // a tela pode sumir por um instante depois de enviar: só para após 6 s fora
                if (atual > 0) {
                    long agora = SystemClock.elapsedRealtime();
                    if (foraDesde == 0) foraDesde = agora;
                    else if (agora - foraDesde > 6000) parar("Você saiu do WhatsApp. Enviadas " + atual);
                }
                return;
            }
            foraDesde = 0;
            AccessibilityNodeInfo campo = achar(raiz, pacote + ":id/entry");
            AccessibilityNodeInfo nome = achar(raiz, pacote + ":id/conversation_contact_name");
            if (campo != null) campo.refresh(); // evita ler texto antigo guardado pelo Android
            if (campo == null || nome == null || nome.getText() == null) {
                java.util.LinkedHashSet<String> nomes = new java.util.LinkedHashSet<>();
                listar(raiz, nomes, 0);
                etapa = "tela não reconhecida (campo " + (campo == null ? "não" : "sim")
                        + ", nome " + (nome == null || nome.getText() == null ? "não" : "sim")
                        + ").\nNa tela: " + nomes;
                return;
            }
            String conversa = nome.getText().toString();
            if (contato != null && !contato.equals(conversa)) {
                parar("A conversa mudou. Envio interrompido");
                return;
            }
            String escrito = campo.getText() == null ? "" : campo.getText().toString();
            String mensagem = fila.get(atual);
            if (limpo(escrito).equals(limpo(mensagem))) {
                etapa = "botão de enviar não encontrado";
                AccessibilityNodeInfo enviar = achar(raiz, pacote + ":id/send");
                if (enviar != null && enviar.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    contato = conversa;
                    atual++;
                    tentativas = 0;
                    ultimoAvanco = SystemClock.elapsedRealtime();
                    if (atual >= fila.size()) parar("Envio concluído");
                }
            } else if (atual > 0) {
                etapa = "o texto do próximo item não entrou no campo";
                escrever(campo, mensagem);
            }
        }
    }

    /** Primeiro escreve direto; se o texto não entrar, cola. */
    private void escrever(AccessibilityNodeInfo campo, String mensagem) {
        campo.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        if (tentativas++ < 2) {
            Bundle texto = new Bundle();
            texto.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, mensagem);
            if (campo.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, texto)) return;
        }
        ClipboardManager area = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        area.setPrimaryClip(ClipData.newPlainText("item", mensagem));
        Bundle tudo = new Bundle();
        tudo.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0);
        tudo.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,
                campo.getText() == null ? 0 : campo.getText().length());
        campo.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, tudo);
        campo.performAction(AccessibilityNodeInfo.ACTION_PASTE);
    }

    /** Compara só letras e números, porque o WhatsApp pode ajustar marcadores e espaços. */
    private static String limpo(String t) {
        return t.replaceAll("[^\\p{L}\\p{N}]", "");
    }

    /** Só os identificadores das partes da tela do WhatsApp, sem nenhum texto das conversas. */
    private static void listar(AccessibilityNodeInfo no, java.util.Set<String> nomes, int nivel) {
        if (no == null || nivel > 30 || nomes.size() >= 30) return;
        String id = no.getViewIdResourceName();
        if (id != null) nomes.add(id.substring(id.indexOf('/') + 1));
        for (int i = 0; i < no.getChildCount(); i++) listar(no.getChild(i), nomes, nivel + 1);
    }

    private static AccessibilityNodeInfo achar(AccessibilityNodeInfo raiz, String id) {
        List<AccessibilityNodeInfo> nos = raiz.findAccessibilityNodeInfosByViewId(id);
        return nos.isEmpty() ? null : nos.get(0);
    }

    private void parar(String aviso) {
        relatorio = aviso;
        fila.clear();
        Toast.makeText(this, aviso, Toast.LENGTH_LONG).show();
    }
}
