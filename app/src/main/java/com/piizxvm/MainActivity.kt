package com.piizxvm

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.net.Uri
import android.content.Intent
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.launch

private val Bg = Color(0xFF080D18)
private val SurfaceColor = Color(0xFF111A2B)
private val Surface2 = Color(0xFF18243A)
private val Accent = Color(0xFF6C8CFF)
private val Muted = Color(0xFF91A0B8)
private val White = Color(0xFFF4F7FF)
private val Danger = Color(0xFFFF5D68)

private enum class Platform(val label: String, val detail: String, val symbol: String) {
    WINDOWS("Windows", "Desktop Microsoft", "▦"),
    MACOS("macOS", "Desktop Apple", "⌘"),
    LINUX("Linux", "Desktop Linux", "⌁"),
    ANDROID("Android Emulator", "Virtual Android device", "◉")
}

private data class VmSession(val id: Long, val name: String, val platform: Platform, val codespaceName: String = "", val webUrl: String = "")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { XvmApp() }
    }
}

@Composable
private fun XvmApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("xvm_sessions", 0) }
    var sessions by remember { mutableStateOf(loadSessions(prefs.getString("items", "[]") ?: "[]")) }
    var showAdd by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf("home") }
    var active by remember { mutableStateOf<VmSession?>(null) }
    var showSessionMenu by remember { mutableStateOf(false) }
    var desktopUrl by remember(active?.id) { mutableStateOf(active?.let { prefs.getString("desktop_${it.id}", "") } ?: "") }
    var githubUser by remember { mutableStateOf(prefs.getString("github_user", null)) }
    var deviceCode by remember { mutableStateOf<DeviceCode?>(null) }
    var authBusy by remember { mutableStateOf(false) }
    var createBusy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    DisposableEffect(page, active?.id) {
        val activity = context as? Activity
        val previousOrientation = activity?.requestedOrientation
        if (page == "viewer") {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            @Suppress("DEPRECATION")
            activity?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            @Suppress("DEPRECATION")
            activity?.window?.decorView?.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        onDispose {
            if (previousOrientation != null) activity?.requestedOrientation = previousOrientation
        }
    }

    fun persist(next: List<VmSession>) {
        sessions = next
        prefs.edit().putString("items", saveSessions(next)).apply()
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Bg,
            surface = SurfaceColor,
            onBackground = White,
            onSurface = White
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Bg) {
            when (page) {
                "about" -> AboutPage(onBack = { page = "home" })
                "remote" -> RemotePlaceholder(
                    session = active,
                    desktopUrl = desktopUrl,
                    onUrlChange = { desktopUrl = it; active?.let { item -> prefs.edit().putString("desktop_${item.id}", it).apply() } },
                    onBack = { active = null; page = "home" },
                    onMenu = { showSessionMenu = true },
                    onConnect = { page = "viewer" }
                )
                "viewer" -> RemoteDesktopViewer(url = desktopUrl, onBack = { page = "remote" })
                else -> HomePage(
                    sessions = sessions,
                    githubUser = githubUser,
                    statusMessage = statusMessage,
                    onLogin = { if (!authBusy) scope.launch { authBusy = true; runCatching { GitHubAuth.requestDeviceCode() }.onSuccess { deviceCode = it }.onFailure { statusMessage = it.message ?: "Login gagal" }; authBusy = false } },
                    onLogout = { TokenVault.clear(context); prefs.edit().remove("github_user").apply(); githubUser = null; statusMessage = "GitHub terputus." },
                    onAdd = { showAdd = true },
                    onAbout = { page = "about" },
                    onOpen = {
                        active = it
                        page = "remote"
                    }
                )
            }
        }
    }

    if (deviceCode != null) {
        AlertDialog(onDismissRequest = { if (!authBusy) deviceCode = null }, containerColor = Surface2,
            title = { Text("Login GitHub", color = White, fontWeight = FontWeight.Bold) },
            text = { Column { Text("Buka halaman GitHub dan masukkan kode ini:", color = Muted); Text(deviceCode!!.userCode, color = White, fontSize = 26.sp, fontWeight = FontWeight.Bold); Text(statusMessage, color = Muted, fontSize = 12.sp) } },
            confirmButton = { TextButton(onClick = { val url = deviceCode?.verificationUri; if (url != null) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))); if (!authBusy) { val code = deviceCode; if (code != null) scope.launch { authBusy = true; statusMessage = "Menunggu persetujuan…"; runCatching { val pair = GitHubAuth.pollForToken(code); val identity = GitHubAuth.identity(pair.first); TokenVault.save(context, pair.first, pair.second); identity }.onSuccess { githubUser = it.login; prefs.edit().putString("github_user", it.login).apply(); deviceCode = null; statusMessage = "Login berhasil." }.onFailure { statusMessage = it.message ?: "Login gagal"; deviceCode = null }; authBusy = false } } }) { Text(if (authBusy) "Menunggu…" else "Saya sudah mengizinkan", color = Accent) } },
            dismissButton = { TextButton(onClick = { if (!authBusy) deviceCode = null }) { Text("Tutup", color = Muted) } }
        )
    }

    if (showAdd) {
        AddSessionDialog(
            onDismiss = { showAdd = false },
            onCreate = { platform, name ->
                showAdd = false
                val token = TokenVault.access(context)
                if (token.isNullOrBlank()) {
                    statusMessage = "Login GitHub terlebih dahulu."
                } else if (!createBusy) {
                    createBusy = true
                    statusMessage = "Sedang membuat Linux Codespace…"
                    scope.launch {
                        runCatching { GitHubAuth.createLinuxCodespace(token, name.ifBlank { "Xvm Linux" }) }
                            .onSuccess { created ->
                                val newSession = VmSession(System.currentTimeMillis(), name.ifBlank { "Linux Desktop" }, Platform.LINUX, created.name, created.webUrl)
                                persist(sessions + newSession)
                                statusMessage = "Linux Codespace berhasil dibuat."
                            }
                            .onFailure { statusMessage = "Gagal membuat Codespace: ${it.message}" }
                        createBusy = false
                    }
                }
            }
        )
    }

    if (showSessionMenu) {
        AlertDialog(
            onDismissRequest = { showSessionMenu = false },
            containerColor = Surface2,
            title = { Text("Menu sesi", color = White, fontWeight = FontWeight.Bold) },
            text = { Text("Sesi ini masih berupa profil lokal. Koneksi server VM belum dikonfigurasi.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    active?.let { item -> persist(sessions.filterNot { it.id == item.id }) }
                    active = null
                    page = "home"
                    showSessionMenu = false
                }) { Text("Hapus sesi", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { showSessionMenu = false }) { Text("Tutup") }
            }
        )
    }
}

@Composable
private fun HomePage(
    sessions: List<VmSession>,
    githubUser: String?,
    statusMessage: String,
    onLogin: () -> Unit,
    onOpenLogin: () -> Unit,
    onConfirmLogin: () -> Unit,
    onLogout: () -> Unit,
    onAdd: () -> Unit,
    onAbout: () -> Unit,
    onOpen: (VmSession) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Bg).statusBarsPadding().padding(horizontal = 22.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 26.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(44.dp).background(Accent, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("X", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Black)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Xvm", color = White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text("YOUR VIRTUAL SPACE", color = Muted, fontSize = 9.sp, letterSpacing = 2.sp)
            }
            IconButton(onClick = onAbout) {
                Icon(Icons.Default.Info, contentDescription = "About", tint = Muted)
            }
        }

        Row(Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(if (githubUser == null) "GitHub belum terhubung" else "@$githubUser", color = White, fontWeight = FontWeight.SemiBold); Text(statusMessage.ifBlank { "Login untuk membuat Codespace milikmu." }, color = Muted, fontSize = 11.sp) }
            if (githubUser == null) TextButton(onClick = onLogin) { Text("Login", color = Accent) } else TextButton(onClick = onLogout) { Text("Keluar", color = Danger) }
        }
        Text("Workspace", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Kelola lingkungan virtualmu.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 5.dp))
        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(18.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.CloudQueue, contentDescription = null, tint = Accent, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Cloud connection", color = White, fontWeight = FontWeight.SemiBold)
                Text(if (githubUser == null) "Login GitHub untuk menghubungkan" else "GitHub Codespaces · Linux", color = Muted, fontSize = 12.sp)
            }
            Box(Modifier.size(8.dp).background(Color(0xFFFFC15C), CircleShape))
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Sesi kamu", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${sessions.size} sesi", color = Muted, fontSize = 12.sp)
        }

        if (sessions.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(Modifier.size(76.dp).background(SurfaceColor, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.DesktopWindows, contentDescription = null, tint = Muted, modifier = Modifier.size(34.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text("Belum ada sesi", color = White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text("Buat sesi pertamamu untuk memulai.", color = Muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(11.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(sessions, key = { it.id }) { session ->
                    SessionCard(session = session, onClick = { onOpen(session) })
                }
            }
        }

        Button(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp).height(54.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent)
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Tambah Sesi", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SessionCard(session: VmSession, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().background(SurfaceColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp).background(Surface2, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Text(session.platform.symbol, color = Accent, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(13.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(session.name, color = White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(session.platform.label, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Icon(Icons.Default.ChevronRight, contentDescription = "Buka", tint = Muted)
    }
}

@Composable
private fun AddSessionDialog(onDismiss: () -> Unit, onCreate: (Platform, String) -> Unit) {
    var selected by remember { mutableStateOf(Platform.LINUX) }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface2,
        title = { Text("Tambah sesi", color = White, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Platform yang tersedia", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                listOf(Platform.LINUX).forEach { platform ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .background(if (selected == platform) Color(0xFF26385A) else SurfaceColor, RoundedCornerShape(12.dp))
                            .clickable { selected = platform }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(platform.symbol, color = Accent, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                        Column(Modifier.weight(1f)) {
                            Text(platform.label, color = White, fontWeight = FontWeight.Medium)
                            Text(platform.detail, color = Muted, fontSize = 11.sp)
                        }
                        RadioButton(selected == platform, onClick = { selected = platform }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama sesi (opsional)") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = White, unfocusedTextColor = White,
                        focusedBorderColor = Accent, unfocusedBorderColor = Muted,
                        focusedLabelColor = Accent, unfocusedLabelColor = Muted
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(selected, name.ifBlank { selected.label }) }) {
                Text("Buat sesi", color = Accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal", color = Muted) } }
    )
}

@Composable
private fun RemotePlaceholder(
    session: VmSession?,
    desktopUrl: String,
    onUrlChange: (String) -> Unit,
    onBack: () -> Unit,
    onMenu: () -> Unit,
    onConnect: () -> Unit
) {
    val context = LocalContext.current
    var error by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = White) }
                Column(Modifier.weight(1f)) {
                    Text(session?.name ?: "Remote session", color = White, fontWeight = FontWeight.Bold)
                    Text(session?.platform?.label ?: "", color = Muted, fontSize = 12.sp)
                }
                IconButton(onClick = onMenu) { Icon(Icons.Default.MoreVert, contentDescription = "Menu sesi", tint = White) }
            }
            Spacer(Modifier.height(22.dp))
            Icon(Icons.Default.DesktopWindows, contentDescription = null, tint = Accent, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text("Hubungkan desktop Linux", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Codespace Linux milik akun GitHub kamu. Buka Codespace, lalu ambil URL port 6080 dari tab Ports.", color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(
                value = desktopUrl,
                onValueChange = { onUrlChange(it); error = "" },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("URL desktop Codespaces") },
                placeholder = { Text("https://NAMA-6080.app.github.dev") },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = White, unfocusedTextColor = White,
                    focusedBorderColor = Accent, unfocusedBorderColor = Muted,
                    focusedLabelColor = Accent, unfocusedLabelColor = Muted
                )
            )
            if (error.isNotBlank()) Text(error, color = Danger, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    val uri = runCatching { Uri.parse(desktopUrl.trim()) }.getOrNull()
                    val host = uri?.host.orEmpty()
                    if (uri?.scheme != "https" || !host.endsWith(".app.github.dev")) {
                        error = "Masukkan URL HTTPS Codespaces yang berakhiran .app.github.dev."
                    } else {
                        onConnect()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Accent)
            ) {
                Icon(Icons.Default.OpenInBrowser, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Hubungkan Desktop")
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    val target = session?.webUrl?.takeIf { it.startsWith("https://") } ?: "https://github.com/codespaces"
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Cloud, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Buka Codespace")
            }
            Spacer(Modifier.height(16.dp))
            Text("Di halaman Codespace, tunggu desktop siap. Pada tab Ports, buka port 6080 dengan visibilitas Private, lalu salin URL HTTPS-nya ke kolom di atas. Jangan ubah menjadi Public.", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.weight(1f))
            Text("Xvm Linux desktop · GitHub Codespaces", color = Muted, fontSize = 11.sp)
        }
        Surface(
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 3.dp).size(42.dp).clickable(onClick = onMenu),
            shape = CircleShape,
            color = Danger,
            shadowElevation = 8.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MoreVert, contentDescription = "Buka menu sesi", tint = Color.White)
            }
        }
    }
}

@Composable
private fun RemoteDesktopViewer(url: String, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    loadUrl(url)
                }
            },
            update = { webView -> if (webView.url != url) webView.loadUrl(url) }
        )
        IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0x88000000), CircleShape)
        ) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = Color.White)
        }
    }
}

@Composable
private fun AboutPage(onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().padding(22.dp)) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Kembali", tint = White) }
        Spacer(Modifier.height(28.dp))
        Box(Modifier.size(76.dp).background(Accent, RoundedCornerShape(24.dp)), contentAlignment = Alignment.Center) {
            Text("X", color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(18.dp))
        Text("Xvm", color = White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("Version 1.2.1", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(24.dp))
        InfoRow("Developer", "piiZx")
        InfoRow("Platform", "Android")
        InfoRow("Status", "Early development")
        Spacer(Modifier.height(20.dp))
        Text("Tentang aplikasi", color = White, fontWeight = FontWeight.Bold)
        Text(
            "Xvm adalah aplikasi pengelola sesi lingkungan virtual. Aplikasi ini gratis digunakan saat ini. Kebijakan harga dapat berubah sesuai kebijakan developer.",
            color = Muted, fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp)
        )
        Spacer(Modifier.height(18.dp))
        Text(
            "Dilarang memodifikasi, mendistribusikan ulang, atau menggunakan bagian aplikasi ini tanpa izin developer.",
            color = Muted, fontSize = 12.sp, lineHeight = 18.sp
        )
        Spacer(Modifier.weight(1f))
        Button(
            onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/6285129853168"))) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Surface2)
        ) { Icon(Icons.Default.BugReport, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Laporkan Bug") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://whatsapp.com/channel/0029VbDlzlq2phHNpX6Suo24"))) },
            modifier = Modifier.fillMaxWidth()
        ) { Icon(Icons.Default.Campaign, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Join Channel") }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 13.sp)
        Text(value, color = White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

private fun loadSessions(raw: String): List<VmSession> = runCatching {
    val arr = JSONArray(raw)
    buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val platform = Platform.valueOf(obj.optString("platform", "ANDROID"))
            add(VmSession(obj.optLong("id"), obj.optString("name"), platform, obj.optString("codespaceName"), obj.optString("webUrl")))
        }
    }
}.getOrDefault(emptyList())

private fun saveSessions(sessions: List<VmSession>): String {
    val arr = JSONArray()
    sessions.forEach {
        arr.put(JSONObject().put("id", it.id).put("name", it.name).put("platform", it.platform.name).put("codespaceName", it.codespaceName).put("webUrl", it.webUrl))
    }
    return arr.toString()
}
