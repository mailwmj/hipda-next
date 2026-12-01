package net.jejer.hipda.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import net.jejer.hipda.data.update.DefaultUpdateController
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateUserAgentInterceptor
import okhttp3.CookieJar
import okhttp3.OkHttpClient

/** Qualifier for the isolated [OkHttpClient] dedicated to GitHub Release update checks and downloads. */
@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class UpdateHttpClient

@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {

    @Binds
    @Singleton
    abstract fun bindUpdateController(impl: DefaultUpdateController): UpdateController

    companion object {
        private const val CONNECT_TIMEOUT_SECONDS = 15L
        private const val READ_TIMEOUT_SECONDS = 30L

        @Provides
        @Singleton
        @UpdateHttpClient
        fun provideUpdateOkHttpClient(): OkHttpClient =
            OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .cookieJar(CookieJar.NO_COOKIES)
                .addInterceptor(UpdateUserAgentInterceptor())
                .build()
    }
}
