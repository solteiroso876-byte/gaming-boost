package com.g20.gamingboost

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var info: TextView
    private lateinit var msg: TextView
    private lateinit var toggle: Button
    private val h = Handler(Looper.getMainLooper())
    private val loop = object : Runnable {
        override fun run() { render(); h.postDelayed(this, 3000) }
    }
    private val adbCmd = "adb shell pm grant com.g20.gamingboost android.permission.WRITE_SECURE_SETTINGS"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (16 * d).toInt(); setPadding(p, p, p, p)
            setBackgroundColor(0xFF101827.toInt())
        }
        fun label(t: String, size: Float, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(0xFFFFFFFF.toInt())
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            root.addView(this)
        }
        fun btn(t: String, a: () -> Unit) = Button(this).apply {
            text = t; setOnClickListener { a() }; root.addView(this)
        }

        label("GAMING BOOST G20 — MODO JOGO", 21f, true)
        msg = label("Ative o Modo Jogo, abra o Discord e depois o Roblox.", 14f)
        toggle = btn("") { if (BoostService.running) stopBoost() else startBoost() }
        info = label("Lendo dados…", 14f)
        btn("Limpar RAM agora (1 vez)") { cleanOnce() }
        btn("Abrir Discord") { open(Booster.DISCORD, "Discord") }
        btn("Abrir Roblox") { open(Booster.ROBLOX, "Roblox") }
        btn("Apps que NÃO devem ser fechados") { chooseProtected() }
        root.addView(CheckBox(this).apply {
            text = "Limitar brilho a ~40% no Modo Jogo (menos calor)"
            setTextColor(0xFFFFFFFF.toInt())
            isChecked = Booster.prefs(this@MainActivity).getBoolean("dim", false)
            setOnCheckedChangeListener { _, v -> Booster.prefs(this@MainActivity).edit().putBoolean("dim", v).apply() }
        })

        label("Permissões (uma vez só)", 18f, true)
        btn("1) Permitir alterar config. do sistema") {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Exception) { msg.text = "Não foi possível abrir essa tela." }
        }
        btn("2) Opções do desenvolvedor") {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            catch (_: Exception) { msg.text = "Ative: Configurações > Sobre o telefone > toque 7x em Número da versão." }
        }
        label("Lá, em \"Limite de processos em segundo plano\", escolha \"No máximo 4 processos\". " +
            "Isso faz o Android descartar apps parados sozinho, o tempo todo, e é o que mais ajuda com 4 GB de RAM.", 13f)
        btn("3) Copiar comando ADB (opcional, PC)") {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("adb", adbCmd))
            msg.text = "Comando copiado. Rode no PC com o celular em depuração USB. Libera o modo avançado."
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val p = Booster.prefs(this)
        if (p.getBoolean("active", false) && !BoostService.running) {
            Booster.restoreTweaks(this); p.edit().putBoolean("active", false).apply()
        }
        h.post(loop)
    }

    override fun onPause() { h.removeCallbacks(loop); super.onPause() }

    private fun startBoost() {
        val i = Intent(this, BoostService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        msg.text = "Modo Jogo ligado. Abra o Discord (entre na call) e depois o Roblox."
        h.postDelayed({ render() }, 800)
    }

    private fun stopBoost() {
        stopService(Intent(this, BoostService::class.java))
        msg.text = "Modo Jogo desligado. Ajustes de tela restaurados."
        h.postDelayed({ render() }, 500)
    }

    private fun cleanOnce() {
        msg.text = "Fechando apps em segundo plano…"
        Thread {
            Booster.cleanReport(this)
            runOnUiThread { msg.text = Booster.prefs(this).getString("last_clean", "") ?: ""; render() }
        }.start()
    }

    private fun open(pkg: String, name: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) startActivity(i) else msg.text = "$name não está instalado."
    }

    private fun chooseProtected() {
        val pm = packageManager
        val apps = pm.getInstalledApplications(0)
            .filter { Booster.isKillable(it) && it.packageName != Booster.ROBLOX && it.packageName != Booster.DISCORD && it.packageName != packageName }
            .sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        val names = apps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
        val cur = (Booster.prefs(this).getStringSet("protected", emptySet()) ?: emptySet()).toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].packageName in cur }
        AlertDialog.Builder(this)
            .setTitle("Marque o que NÃO fechar")
            .setMultiChoiceItems(names, checked) { _, i, on ->
                if (on) cur.add(apps[i].packageName) else cur.remove(apps[i].packageName)
            }
            .setPositiveButton("Salvar") { _, _ -> Booster.prefs(this).edit().putStringSet("protected", cur).apply() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun render() {
        val p = Booster.prefs(this)
        val mem = Booster.memInfo(this)
        val temp = Booster.batteryTemp(this)
        val on = BoostService.running
        toggle.text = if (on) "DESATIVAR MODO JOGO" else "ATIVAR MODO JOGO"
        toggle.setBackgroundColor(if (on) 0xFFB3261E.toInt() else 0xFF1B8A3B.toInt())
        toggle.setTextColor(0xFFFFFFFF.toInt())
        val sb = StringBuilder()
        sb.append("Modo Jogo: ").append(if (on) "ATIVO" else "desligado").append('\n')
        sb.append("RAM livre: ${mem.availMem shr 20} MB de ${mem.totalMem shr 20} MB")
        if (mem.lowMemory) sb.append("  ⚠ pouca memória")
        sb.append('\n')
        sb.append("Tela agora: ${Booster.currentHz(this).toInt()} Hz\n")
        sb.append("Bateria: " + (if (temp >= 0) String.format(Locale.US, "%.1f °C", temp) else "--") +
            (if (Booster.charging(this)) " • carregando" else "") +
            (if (Booster.hot(this)) "  ⚠ AQUECENDO" else "") + '\n')
        p.getString("last_clean", null)?.let { sb.append("Última limpeza: $it\n") }
        p.getString("tw_log", null)?.takeIf { on }?.let { sb.append(it).append('\n') }
        sb.append('\n')
        sb.append("Permissão 1 (60 Hz/brilho): ").append(if (Booster.canWriteSystem(this)) "✔" else "✖ falta").append('\n')
        sb.append("Permissão 3 (modo avançado): ").append(if (Booster.hasSecure(this)) "✔" else "✖ opcional")
        info.text = sb.toString()
    }
}
