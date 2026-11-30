package com.nuvio.app.features.library

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.hero_add_to_library
import nuvio.composeapp.generated.resources.library_remove_confirm
import nuvio.composeapp.generated.resources.library_status_dropped
import nuvio.composeapp.generated.resources.library_status_on_hold
import nuvio.composeapp.generated.resources.library_status_plan_to_watch
import nuvio.composeapp.generated.resources.native_library_status_picker_subtitle
import org.jetbrains.compose.resources.stringResource

@Composable
fun NativeLibraryStatusPickerDialog(
    visible: Boolean,
    title: String,
    selectedStatus: NativeLibraryStatus,
    isSaved: Boolean,
    onStatusSelected: (NativeLibraryStatus) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
) {
    if (!visible) return

    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.hero_add_to_library),
        message = title,
    ) {
        Text(
            text = stringResource(Res.string.native_library_status_picker_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        DialogOption(
            text = stringResource(Res.string.library_status_plan_to_watch),
            selected = selectedStatus == NativeLibraryStatus.PLAN_TO_WATCH,
            onClick = { onStatusSelected(NativeLibraryStatus.PLAN_TO_WATCH) },
            role = Role.RadioButton,
        )
        DialogOption(
            text = stringResource(Res.string.library_status_dropped),
            selected = selectedStatus == NativeLibraryStatus.DROPPED,
            onClick = { onStatusSelected(NativeLibraryStatus.DROPPED) },
            role = Role.RadioButton,
        )
        DialogOption(
            text = stringResource(Res.string.library_status_on_hold),
            selected = selectedStatus == NativeLibraryStatus.ON_HOLD,
            onClick = { onStatusSelected(NativeLibraryStatus.ON_HOLD) },
            role = Role.RadioButton,
        )

        DialogButtons {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onDismiss,
            )
            if (isSaved) {
                DialogButton(
                    text = stringResource(Res.string.library_remove_confirm),
                    onClick = onRemove,
                    style = DialogButtonStyle.Destructive,
                )
            }
            DialogButton(
                text = stringResource(Res.string.action_save),
                onClick = onSave,
                style = DialogButtonStyle.Primary,
            )
        }
    }
}
