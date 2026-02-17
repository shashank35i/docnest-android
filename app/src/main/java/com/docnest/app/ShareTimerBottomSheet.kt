// ShareTimerBottomSheet.kt
package com.docnest.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.docnest.app.databinding.FragmentShareTimerBottomSheetBinding

class ShareTimerBottomSheet : BottomSheetDialogFragment() {

    private var _binding: FragmentShareTimerBottomSheetBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentShareTimerBottomSheetBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnTimerCancel.setOnClickListener { dismiss() }

        binding.btnTimerShare.setOnClickListener {
            val msg = when (binding.rgTimerOptions.checkedRadioButtonId) {
                R.id.rbOneHour -> "Sharing for 1 Hour"
                R.id.rbOneDay -> "Sharing for 1 Day"
                R.id.rbOneWeek -> "Sharing for 1 Week"
                else -> "Sharing indefinitely"
            }
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
