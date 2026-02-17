package com.docnest.app

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import com.docnest.app.databinding.BottomSheetQuickActionsBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class QuickActionsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetQuickActionsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetQuickActionsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.actionScanBill.setOnClickListener {
            startActivitySafe(Intent(requireContext(), OcrScanActivity::class.java))
            dismissAllowingStateLoss()
        }

        binding.actionAddDocument.setOnClickListener {
            startActivitySafe(Intent(requireContext(), AddDocumentActivity::class.java))
            dismissAllowingStateLoss()
        }

        // ✅ Receive Files
        binding.actionReceiveFiles.apply {
            isClickable = true
            isFocusable = true
            setOnClickListener {
                Toast.makeText(requireContext(), "Opening scanner…", Toast.LENGTH_SHORT).show()
                startActivitySafe(Intent(requireContext(), ScanShareQrActivity::class.java))
                dismissAllowingStateLoss()
            }
        }
    }

    private fun startActivitySafe(intent: Intent) {
        runCatching { startActivity(intent) }
            .onFailure {
                Toast.makeText(requireContext(), "Unable to open", Toast.LENGTH_SHORT).show()
            }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
