package com.omvapp.android

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.divider.MaterialDivider

/** 从 WebUI 菜单底部“服务器 / 账户”项弹出的快速切换面板。 */
object AccountSwitcher {

    fun show(activity: Activity, repo: ServerRepository, onSelect: (Server, Account) -> Unit) {
        val dialog = BottomSheetDialog(activity)
        val ctx = dialog.context
        fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

        val cur = repo.current()
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(16))
        }

        list.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.switcher_title)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
            setPadding(dp(24), dp(8), dp(24), dp(12))
        })

        val ripple = TypedValue().also {
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
        }.resourceId
        val primary = MaterialColors.getColor(list, androidx.appcompat.R.attr.colorPrimary)
        val iconMuted = MaterialColors.getColor(list, com.google.android.material.R.attr.colorOnSurfaceVariant)

        repo.servers().forEachIndexed { idx, s ->
            if (idx > 0) list.addView(MaterialDivider(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8); bottomMargin = dp(8) }
            })
            val isCurrentServer = cur != null && cur.first.id == s.id
            val serverHeader = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(8), dp(24), dp(4))
                if (s.accounts.isNotEmpty() && !isCurrentServer) {
                    setBackgroundResource(ripple)
                    isClickable = true
                    setOnClickListener {
                        dialog.dismiss()
                        onSelect(s, s.accounts.first())
                    }
                }
            }
            serverHeader.addView(TextView(ctx).apply {
                text = "${s.displayName}  [${s.type.label}]"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleSmall)
                setTextColor(primary)
            })
            serverHeader.addView(TextView(ctx).apply {
                text = s.url
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
                alpha = 0.7f
            })
            list.addView(serverHeader)
            if (s.accounts.isEmpty()) {
                list.addView(TextView(ctx).apply {
                    text = ctx.getString(R.string.no_accounts)
                    alpha = 0.6f
                    setPadding(dp(24), dp(8), dp(24), dp(8))
                })
            }
            s.accounts.forEach { a ->
                val selected = cur != null && cur.first.id == s.id && cur.second.id == a.id
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(52)
                    setPadding(dp(24), 0, dp(24), 0)
                    setBackgroundResource(ripple)
                    isClickable = true
                    setOnClickListener {
                        dialog.dismiss()
                        if (!selected) onSelect(s, a)
                    }
                }
                row.addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_account)
                    setColorFilter(if (selected) primary else iconMuted)
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(16) }
                })
                row.addView(TextView(ctx).apply {
                    text = a.username
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                    if (selected) {
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(primary)
                    }
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (selected) {
                    row.addView(ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(primary)
                        layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
                    })
                }
                list.addView(row)
            }
        }

        list.addView(MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = ctx.getString(R.string.manage_servers)
            setIconResource(R.drawable.ic_settings)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(dp(24), dp(16), dp(24), 0) }
            setOnClickListener {
                dialog.dismiss()
                activity.startActivity(Intent(activity, ServerListActivity::class.java))
            }
        })

        dialog.setContentView(ScrollView(ctx).apply { addView(list) })
        dialog.behavior.skipCollapsed = true
        dialog.setOnShowListener { dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED }
        dialog.show()
    }
}
