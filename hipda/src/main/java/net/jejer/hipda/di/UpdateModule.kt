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
import net.jejer.hipda.data.update.UPDATE_USER_AGENT
import net.jejer.hipda.data.update.UpdateController
import okhttp3.CookieJar
import okhttp3.OkHttpClient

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
        @Provides
        @Singleton
        @UpdateHttpClient
        fun provideUpdateOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(30L, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .cookieJar(CookieJar.NO_COOKIES)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", UPDATE_USER_AGENT).build())
            }
            .build()
    }
}
