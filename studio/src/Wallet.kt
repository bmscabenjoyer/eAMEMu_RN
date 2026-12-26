package dev.nulldori.eamemu.studio

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.nfc.NfcAdapter
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import dev.nulldori.eamemu.A
import java.security.SecureRandom
import java.util.concurrent.Executors

private val io = Executors.newSingleThreadExecutor()
private val mint = Color.rgb(110, 245, 202)
private val muted = Color.rgb(173, 183, 202)
private val ink = Color.rgb(13, 17, 27)

class Wallet : Activity() {
    private val prefs by lazy { getSharedPreferences("wallet", MODE_PRIVATE) }
    private val ids get() = prefs.getString("ids", "")!!.split(",").filter { it.isNotEmpty() }
    private var selected: String?
        get() = prefs.getString("selected", null)?.takeIf { it in ids }
        set(value) { prefs.edit().putString("selected", value).apply() }
    private val converter = A()
    private var picking: String? = null
    private var resumed = false
    private var status = State.IDLE
    private lateinit var list: ListView
    private val reader: Reader = Reader(this) {
        status = it
        cards.notifyDataSetChanged()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (resumed && intent.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
                reader.start(selected)
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(s: String, size: Int, color: Int = Color.WHITE) = TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(color)
        setSingleLine()
        ellipsize = android.text.TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun pill(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(24).toFloat()
    }
    private fun button(s: String, action: () -> Unit) = label(s, 14, mint).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        minHeight = dp(48)
        isFocusable = true
        setOnClickListener { action() }
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    @Suppress("DEPRECATION")
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        picking = saved?.getString("picking")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ink)
            setOnApplyWindowInsetsListener { view, insets ->
                view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
                insets
            }
        }
        val header = LinearLayout(this).apply {
            setPadding(dp(20), dp(16), dp(20), dp(16))
            gravity = Gravity.CENTER_VERTICAL
            addView(label("내 카드", 27).apply { typeface = Typeface.DEFAULT_BOLD }, 0, dp(52))
            (getChildAt(0).layoutParams as LinearLayout.LayoutParams).weight = 1f
            addView(button("＋ 카드 추가") { edit(null) }.apply {
                setTextColor(ink)
                background = pill(mint)
            })
        }
        root.addView(header)
        val empty = label("카드를 추가하고 나만의 사진을 입혀 보세요.", 15, muted)
        empty.gravity = Gravity.CENTER
        root.addView(empty, -1, -1)
        list = ListView(this).apply {
            divider = null
            setPadding(dp(18), 0, dp(18), dp(16))
            clipToPadding = false
            adapter = cards
            emptyView = empty
        }
        root.addView(list, -1, -1)
        setContentView(root)
        val filter = IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        reader.start(selected)
    }
    override fun onPause() {
        resumed = false
        reader.stop()
        super.onPause()
    }
    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }
    override fun onSaveInstanceState(state: Bundle) {
        state.putString("picking", picking)
        super.onSaveInstanceState(state)
    }

    private fun edit(id: String?) {
        val name = EditText(this).apply {
            setSingleLine()
            filters = arrayOf(android.text.InputFilter.LengthFilter(32))
            setText(id?.let { prefs.getString(it, "") } ?: "eAM")
            selectAll()
        }
        AlertDialog.Builder(this).setTitle(if (id == null) "새 카드 이름" else "카드 이름 변경")
            .setView(name).setNegativeButton("취소", null)
            .setPositiveButton("저장") { _, _ ->
                val sid = id ?: ("02FE" + ByteArray(6).also { SecureRandom().nextBytes(it) }
                    .joinToString("") { "%02X".format(it) })
                val update = prefs.edit().putString(sid, name.text.toString().trim().ifBlank { "eAM" })
                if (id == null) update.putString("ids", (listOf(sid) + ids).joinToString(","))
                update.apply()
                cards.notifyDataSetChanged()
                if (id == null) list.setSelection(0)
            }.show()
    }

    private fun menu(sid: String) {
        AlertDialog.Builder(this).setTitle(prefs.getString(sid, ""))
            .setItems(arrayOf("이름 변경", "기본 디자인으로 복원", "카드 삭제")) { _, choice ->
                when (choice) {
                    0 -> edit(sid)
                    1 -> clearArt(sid)
                    2 -> AlertDialog.Builder(this).setTitle("카드를 삭제할까요?")
                        .setMessage("카드 번호와 사진을 복구할 수 없습니다.")
                        .setNegativeButton("취소", null).setPositiveButton("삭제") { _, _ ->
                            if (selected == sid) {
                                selected = null
                                reader.stop()
                            }
                            prefs.edit().remove(sid).putString("ids", (ids - sid).joinToString(",")).apply()
                            clearArt(sid)
                        }.show()
                }
            }.show()
    }

    private fun clearArt(sid: String) {
        io.execute { android.util.AtomicFile(art(sid)).delete() }
        cards.notifyDataSetChanged()
    }

    private fun choose(sid: String) {
        picking = sid
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        try { startActivityForResult(intent, 42) }
        catch (_: ActivityNotFoundException) { toast("사진 선택기를 열 수 없습니다.") }
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != 42) return
        val sid = picking ?: return
        picking = null
        if (result != RESULT_OK || sid !in ids) return
        val uri = data?.data ?: return
        io.execute {
            val error = try {
                importArt(uri, sid)
                null
            } catch (_: SecurityException) {
                "사진 접근 권한이 없습니다. 사진을 다시 선택해 주세요."
            } catch (_: ArtWriteException) {
                "사진 저장 실패. 기기 저장 공간을 확인해 주세요."
            } catch (_: IllegalArgumentException) {
                "이미지를 해석할 수 없습니다. JPG 또는 PNG를 선택해 주세요."
            } catch (_: java.io.IOException) {
                "사진을 열 수 없습니다. 기기에 저장된 파일을 선택해 주세요."
            } catch (e: Exception) {
                "사진 처리 실패 (${e.javaClass.simpleName})"
            }
            runOnUiThread {
                if (!isDestroyed) {
                    if (error != null) toast(error)
                    cards.notifyDataSetChanged()
                }
            }
        }
    }

    private fun toggle(sid: String) {
        if (selected == sid && status == State.OFF) {
            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
            return
        }
        if (selected == sid && status == State.FAILED) {
            val repair = reader.failure.startsWith("N2-S")
            val hint = if (repair) "서비스 갱신을 누른 뒤 화면을 열어 두세요. 약 14초 후 결과가 표시됩니다."
                else "리더기에서 휴대폰을 떼고 다시 시도하세요. 계속 실패하면 NFC를 껐다 켜 주세요."
            AlertDialog.Builder(this).setTitle("${reader.failure} 실패")
                .setMessage(listOf(reader.detail.trim(' ', '·'), hint)
                    .filter { it.isNotEmpty() }.joinToString("\n\n"))
                .setPositiveButton(if (repair) "서비스 갱신" else "다시 시도") { _, _ ->
                    if (resumed && selected == sid) {
                        if (repair) reader.repair(sid) else reader.start(sid)
                    }
                }
                .setNeutralButton("NFC 설정") { _, _ -> startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                .setNegativeButton("선택 해제") { _, _ ->
                    selected = null
                    reader.stop()
                }.show()
            return
        }
        selected = if (selected == sid) null else sid
        reader.start(selected)
    }

    private val cards = object : BaseAdapter() {
        override fun getCount() = ids.size
        override fun getItem(position: Int) = ids[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
            val sid = getItem(position)
            val current = if (selected == sid) status else State.IDLE
            val number = converter.toKonamiID(sid)
            val row = LinearLayout(this@Wallet).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(18))
            }
            val face = object : FrameLayout(this@Wallet) {
                override fun onMeasure(w: Int, h: Int) {
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(
                        (MeasureSpec.getSize(w) * 0.6306f).toInt(), MeasureSpec.EXACTLY))
                }
            }
            face.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff285375.toInt(), 0xff473590.toInt(), 0xff8a469a.toInt())).apply {
                cornerRadius = dp(20).toFloat()
            }
            face.clipToOutline = true
            face.setOnClickListener { toggle(sid) }
            val photo = ImageView(this@Wallet).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            face.addView(photo, -1, -1)
            io.execute {
                val file = art(sid)
                if (file.exists()) {
                    val bitmap = BitmapFactory.decodeFile(file.path)
                    runOnUiThread { if (!isDestroyed) photo.setImageBitmap(bitmap) }
                }
            }
            face.addView(View(this@Wallet).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x59000000, 0, 0x08000000, 0xcf050716.toInt()))
            }, -1, -1)
            val badge = when (current) {
                State.ACTIVE -> "●  NFC 사용 중"
                State.WAITING -> "연결 중…"
                State.OFF -> "NFC 설정 열기"
                State.FAILED -> "${reader.failure} 실패"
                State.UNSUPPORTED -> "HCE-F 미지원"
                State.IDLE -> "탭하여 사용"
            }
            face.addView(label(badge, 13).apply {
                setPadding(dp(14), 0, dp(14), 0)
                background = pill(if (current == State.ACTIVE) mint else 0xb6151824.toInt())
                if (current == State.ACTIVE) setTextColor(ink)
            }, FrameLayout.LayoutParams(-2, dp(34), Gravity.END or Gravity.TOP).apply {
                setMargins(dp(14), dp(14), dp(14), 0)
            })
            face.addView(label(prefs.getString(sid, "")!!, 23).apply {
                typeface = Typeface.DEFAULT_BOLD
                setShadowLayer(5f, 0f, 1f, Color.BLACK)
            }, FrameLayout.LayoutParams(-1, dp(44), Gravity.BOTTOM).apply {
                setMargins(dp(20), 0, dp(20), dp(38))
            })
            face.addView(label(number.chunked(4).joinToString("  "), 15).apply {
                typeface = Typeface.MONOSPACE
            }, FrameLayout.LayoutParams(-1, dp(30), Gravity.BOTTOM).apply {
                setMargins(dp(20), 0, dp(20), dp(14))
            })
            row.addView(face, -1, -2)
            val actions = LinearLayout(this@Wallet)
            fun add(s: String, action: () -> Unit) {
                actions.addView(button(s, action), LinearLayout.LayoutParams(0, dp(50), 1f))
            }
            add("사진 선택") { choose(sid) }
            add("번호 복사") {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("eAM", number))
                if (Build.VERSION.SDK_INT < 33) toast("번호를 복사했습니다.")
            }
            add("관리") { menu(sid) }
            row.addView(actions, -1, -2)
            return row
        }
    }
}
