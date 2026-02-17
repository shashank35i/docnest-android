package com.docnest.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewParent
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.docnest.app.databinding.ActivitySetDurationBinding
import com.google.android.material.card.MaterialCardView

class SetDurationActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_EXPIRES_AT_MILLIS = "expires_at_millis" // -1 = never
    }

    private lateinit var binding: ActivitySetDurationBinding

    private enum class Choice { MIN_5, HOUR_1, HOUR_24, CUSTOM }

    private var selected: Choice = Choice.HOUR_1
    private var durationCards: Map<Choice, MaterialCardView?> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySetDurationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

        setupClickTargets()

        // Default selection = 1 hour
        select(Choice.HOUR_1)

        binding.btnContinue.setOnClickListener {
            val expiresAt = computeExpiresAtMillis(selected)
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_EXPIRES_AT_MILLIS, expiresAt))
            finish()
        }
    }

    private fun setupClickTargets() {
        val card5 = findParentCard(binding.rb5)
        val card1 = findParentCard(binding.rb1)
        val card24 = findParentCard(binding.rb24)
        val cardCustom = findParentCard(binding.rbCustom)

        durationCards = mapOf(
            Choice.MIN_5 to card5,
            Choice.HOUR_1 to card1,
            Choice.HOUR_24 to card24,
            Choice.CUSTOM to cardCustom
        )

        // Whole card click (best UX)
        card5?.setOnClickListener { select(Choice.MIN_5) }
        card1?.setOnClickListener { select(Choice.HOUR_1) }
        card24?.setOnClickListener { select(Choice.HOUR_24) }
        cardCustom?.setOnClickListener { select(Choice.CUSTOM) }

        // Radio click (still works)
        binding.rb5.setOnClickListener { select(Choice.MIN_5) }
        binding.rb1.setOnClickListener { select(Choice.HOUR_1) }
        binding.rb24.setOnClickListener { select(Choice.HOUR_24) }
        binding.rbCustom.setOnClickListener { select(Choice.CUSTOM) }
    }

    private fun select(choice: Choice) {
        selected = choice

        binding.rb5.isChecked = choice == Choice.MIN_5
        binding.rb1.isChecked = choice == Choice.HOUR_1
        binding.rb24.isChecked = choice == Choice.HOUR_24
        binding.rbCustom.isChecked = choice == Choice.CUSTOM

        // Highlight selected card (stroke)
        val primary = ContextCompat.getColor(this, R.color.color_primary)
        val selectedStroke = dp(2)

        durationCards.forEach { (c, card) ->
            if (card == null) return@forEach
            if (c == choice) {
                card.strokeWidth = selectedStroke
                card.strokeColor = primary
            } else {
                card.strokeWidth = 0
                card.strokeColor = 0x00000000
            }
        }
    }

    private fun computeExpiresAtMillis(choice: Choice): Long {
        val now = System.currentTimeMillis()
        return when (choice) {
            Choice.MIN_5 -> now + 5L * 60L * 1000L
            Choice.HOUR_1 -> now + 60L * 60L * 1000L
            Choice.HOUR_24 -> now + 24L * 60L * 60L * 1000L
            Choice.CUSTOM -> now + 7L * 24L * 60L * 60L * 1000L // stable for now
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()


    // --------- IMPORTANT: no parent ambiguity here ----------
    private fun findParentCard(child: View): MaterialCardView? {
        var p: ViewParent? = child.parent
        while (p != null) {
            if (p is MaterialCardView) return p
            p = p.parent
        }
        return null
    }
}
