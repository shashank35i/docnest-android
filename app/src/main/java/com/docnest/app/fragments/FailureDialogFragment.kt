// FailureDialogFragment.kt
package com.docnest.app.fragments

import android.app.Dialog
import android.os.Bundle
import android.view.*
import androidx.fragment.app.DialogFragment
import com.docnest.app.BackupActivity
import com.docnest.app.BackupCreateBottomSheet
import com.docnest.app.databinding.LayoutDialogBackupFailureBinding

class FailureDialogFragment : DialogFragment() {

    private var _binding: LayoutDialogBackupFailureBinding? = null
    private val binding get() = _binding!!

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = LayoutDialogBackupFailureBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.btnDialogCancel.setOnClickListener { dismiss() }
        binding.btnDialogRetry.setOnClickListener {
            dismiss()
            (activity as? BackupActivity)?.let {
                BackupCreateBottomSheet()
                    .show(it.supportFragmentManager, BackupCreateBottomSheet.TAG)
            }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val TAG = "FailureDialogFragment"
    }
}
