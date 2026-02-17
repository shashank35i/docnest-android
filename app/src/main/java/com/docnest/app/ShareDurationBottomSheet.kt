// ShareDurationBottomSheet.kt
package com.docnest.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.docnest.app.databinding.BottomSheetShareDurationBinding

class ShareDurationBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetShareDurationBinding? = null
    private val binding get() = _binding!!

    interface ShareDurationListener {
        fun onDurationSelected(duration: Duration)
    }

    var listener: ShareDurationListener? = null

    enum class Duration { HOUR_1, DAY_1, WEEK_1, NEVER }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetShareDurationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnCancelShare.setOnClickListener {
            dismiss()
        }

        binding.btnConfirmShare.setOnClickListener {
            val duration = when (binding.rgDuration.checkedRadioButtonId) {
                R.id.rbOneHour -> Duration.HOUR_1
                R.id.rbOneDay -> Duration.DAY_1
                R.id.rbOneWeek -> Duration.WEEK_1
                else -> Duration.NEVER
            }
            listener?.onDurationSelected(duration)
            dismiss()
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "ShareDurationBottomSheet"
    }
}
