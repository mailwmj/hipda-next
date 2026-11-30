package net.jejer.hipda.di

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton
import net.jejer.hipda.data.auth.*
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.ui.CrashLogExceptionHandler

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: DefaultAuthRepository): AuthRepository

    companion object {
        @Provides
        @Singleton
        fun provideLoginErrorLogWriter(
            @ApplicationContext context: Context,
        ): LoginErrorLogWriter = FileLoginErrorLogWriter(
            logsDir = File(context.filesDir, CrashLogExceptionHandler.LOGS_DIR_NAME),
        )

        @Provides
        @Singleton
        fun provideForumHttpClient(
            siteAccessGateway: SiteAccessGateway,
            settingsRepository: SettingsRepository,
            authRepository: AuthRepository,
        ): ForumHttpClient = ForumHttpClient(
            siteAccessGateway = siteAccessGateway,
            settingsRepository = settingsRepository,
            authRepository = authRepository,
        )
    }
}
