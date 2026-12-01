package net.jejer.hipda.data.update

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class DefaultUpdateController @Inject constructor() : UpdateController {

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    override fun autoCheckOnLaunch() = Unit

    override fun checkNow() = Unit

    override fun startUpdate() = Unit

    override fun onInstallPermissionResult() = Unit

    override fun onConfirmIntentLaunched() = Unit

    override fun onConfirmIntentLaunchFailed() = Unit

    override fun cancel() = Unit

    override fun ignoreCurrent() = Unit

    override fun dismiss() = Unit
}
