package com.omvapp.android

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

/** 服务器列表与管理页面。 */
class ServerListActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FIRST_RUN = "first_run"
    }

    private val repo by lazy { ServerRepository.get(this) }
    private val borderlessRipple by lazy {
        TypedValue().also {
            theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        }.resourceId
    }
    private val density by lazy { resources.displayMetrics.density }
    private lateinit var container: LinearLayout
    private lateinit var emptyView: TextView
    private lateinit var fabAdd: ExtendedFloatingActionButton

    private var firstRun = false
    private var autoOpenedEditor = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_server_list)

        firstRun = intent.getBooleanExtra(EXTRA_FIRST_RUN, false)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }

        container = findViewById(R.id.serverContainer)
        emptyView = findViewById(R.id.emptyView)
        fabAdd = findViewById(R.id.fabAdd)
        fabAdd.setOnClickListener { openEditor(null) }

        val scroll = findViewById<View>(R.id.scroll)
        val baseFabMargin = dp(16)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            scroll.updatePadding(bottom = dp(96) + bars.bottom)
            fabAdd.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = baseFabMargin + bars.bottom
            }
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        val list = repo.servers()
        // 首次启动且尚无服务器时，直接进入添加页面；保存返回后直接回到主界面登录。
        if (firstRun) {
            if (list.isEmpty() && !autoOpenedEditor) {
                autoOpenedEditor = true
                openEditor(null)
                return
            }
            if (repo.current() != null) {
                finish()
                return
            }
        }
        render(list)
    }

    private fun openEditor(serverId: String?) {
        val i = Intent(this, ServerEditActivity::class.java)
        if (serverId != null) i.putExtra(ServerEditActivity.EXTRA_SERVER_ID, serverId)
        startActivity(i)
    }

    private fun render(list: List<Server>) {
        container.removeAllViews()
        emptyView.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE

        val cur = repo.current()
        val primary = MaterialColors.getColor(container, androidx.appcompat.R.attr.colorPrimary)
        val outline = MaterialColors.getColor(container, com.google.android.material.R.attr.colorOutlineVariant)
        val iconMuted = MaterialColors.getColor(container, com.google.android.material.R.attr.colorOnSurfaceVariant)

        list.forEach { s ->
            val isCurrent = cur != null && cur.first.id == s.id
            val card = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
                radius = dp(12).toFloat()
                strokeWidth = dp(if (isCurrent) 2 else 1)
                strokeColor = if (isCurrent) primary else outline
                cardElevation = 0f
                isClickable = true
                setOnClickListener { openEditor(s.id) }
            }

            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(14), dp(12), dp(10))
            }

            // 标题行：图标 + 名称 + “当前”标签
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_server)
                setColorFilter(if (isCurrent) primary else iconMuted)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10) }
            })
            header.addView(TextView(this).apply {
                text = "${s.displayName}  [${s.type.label}]"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
                setTypeface(typeface, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (isCurrent) {
                header.addView(TextView(this).apply {
                    text = getString(R.string.current)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium)
                    setTextColor(primary)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                })
            }
            body.addView(header)

            // URL
            body.addView(TextView(this).apply {
                text = s.url
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                alpha = 0.75f
                setPadding(0, dp(4), 0, 0)
            })

            // 账户摘要
            val accSummary = if (s.accounts.isEmpty()) {
                getString(R.string.no_accounts)
            } else {
                val names = s.accounts.joinToString(", ") { it.username }
                "${getString(R.string.accounts_count, s.accounts.size)}: $names"
            }
            body.addView(TextView(this).apply {
                text = accSummary
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                alpha = 0.7f
                setPadding(0, dp(2), 0, dp(8))
            })

            // 操作栏
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }
            if (!isCurrent && s.accounts.isNotEmpty()) {
                actions.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                    text = getString(R.string.set_current)
                    setOnClickListener {
                        repo.setCurrent(s.id, s.accounts.first().id)
                        finish()
                    }
                })
            }
            actions.addView(iconButton(R.drawable.ic_edit, getString(R.string.edit)) {
                openEditor(s.id)
            })
            actions.addView(iconButton(R.drawable.ic_delete, getString(R.string.delete)) {
                confirmDelete(s)
            })
            body.addView(actions)

            card.addView(body)
            container.addView(card)
        }
    }

    private fun iconButton(resId: Int, desc: String, onClick: () -> Unit): ImageButton =
        ImageButton(this).apply {
            setImageResource(resId)
            contentDescription = desc
            setBackgroundResource(borderlessRipple)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { onClick() }
        }

    private fun confirmDelete(s: Server) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.confirm_delete_server, s.displayName))
            .setPositiveButton(R.string.delete) { _, _ ->
                repo.deleteServer(s.id)
                render(repo.servers())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()
}
