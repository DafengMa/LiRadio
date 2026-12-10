package com.liradio.app.radio

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.liradio.app.model.Band
import com.liradio.app.model.BandSpec
import com.liradio.app.model.RadioMode
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * 真正的 FM / AM 射频收音后端。
 *
 * 底层是 AOSP 的 android.hardware.radio（@hide / @SystemApi）隐藏接口：
 *   RadioManager -> listModules / openTuner
 *   RadioTuner   -> setFrequency / start / stop / setVolume
 *
 * 权限 android.permission.ACCESS_RADIO 属于 signature|privileged，
 * 因此只有系统签名应用、ROM 预装应用或 root 后的应用可以真正使用。
 * 普通第三方安装会自动降级到 OFFLINE_CACHE / NETWORK 模式。
 *
 * 这里全部走反射，避免编译期直接依赖隐藏 API。
 */
class SystemTunerBackend(private val context: Context) : RadioBackend {

    override val mode: RadioMode = RadioMode.HARDWARE

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tuner: Any? = null
    private var errorListener: (String) -> Unit = {}

    override fun isAvailable(): Boolean = runCatching {
        val manager = context.getSystemService("radio") ?: return false
        Class.forName("android.hardware.radio.RadioManager").isInstance(manager)
    }.getOrDefault(false)

    override fun onError(listener: (String) -> Unit) {
        errorListener = listener
    }

    override fun play(target: PlayTarget, volume: Int) {
        stop()
        val manager = context.getSystemService("radio")
            ?: throw IllegalStateException("系统广播收音服务不可用")
        val managerClass = Class.forName("android.hardware.radio.RadioManager")

        // 1) 枚举射频模块，优先挑选 AM/FM 模块
        val moduleClass = Class.forName("android.hardware.radio.RadioManager\$RadioModule")
        val modules = ArrayList<Any>()
        val status = managerClass.getMethod("listModules", List::class.java)
            .invoke(manager, modules) as? Int ?: -1
        if (status != 0 || modules.isEmpty()) {
            throw IllegalStateException("本机没有可用的 FM/AM 射频模块")
        }
        val module = modules.firstOrNull { runCatching { intOf(it, "getType") == 0 }.getOrDefault(false) }
            ?: modules.first()

        // 2) 构造频段配置
        val config = buildBandConfig(managerClass, target.band)

        // 3) 打开调谐器
        val callbackClass = Class.forName("android.hardware.radio.RadioTuner\$Callback")
        val callback = Proxy.newProxyInstance(
            callbackClass.classLoader,
            arrayOf(callbackClass),
            TunerCallbackHandler()
        )
        val bandConfigClass = Class.forName("android.hardware.radio.RadioManager\$BandConfig")
        val openTuner = managerClass.getMethod(
            "openTuner",
            Int::class.javaPrimitiveType,
            bandConfigClass,
            Boolean::class.javaPrimitiveType,
            callbackClass,
            Handler::class.java
        )
        val moduleId = intOf(module, "getId")
        tuner = openTuner.invoke(manager, moduleId, config, true, callback, mainHandler)
            ?: throw IllegalStateException("打开收音机调谐器失败")

        // 4) 调频并启动
        val t = requireNotNull(tuner)
        invokeInt(t, "setFrequency", target.frequencyKhz)
        t.javaClass.getMethod("start").invoke(t)
        setVolume(volume)
    }

    override fun setVolume(volume: Int) {
        val t = tuner ?: return
        runCatching {
            t.javaClass.getMethod("setVolume", Int::class.javaPrimitiveType)
                .invoke(t, volume.coerceIn(0, 100))
        }
    }

    override fun stop() {
        val t = tuner ?: return
        runCatching { t.javaClass.getMethod("stop").invoke(t) }
        runCatching { t.javaClass.getMethod("close").invoke(t) }
        tuner = null
    }

    override fun release() = stop()

    private fun buildBandConfig(managerClass: Class<*>, band: Band): Any {
        val range = BandSpec.range(band)
        val region = intField(managerClass, "REGION_ITU_1", 0)
        val spacing = BandSpec.step(band)
        val lower = range.first
        val upper = range.last

        val builderName = "android.hardware.radio.RadioManager\$${band.name}BandConfig\$Builder"
        val builderClass = Class.forName(builderName)
        val candidates: List<Array<*>> = if (band == Band.FM) {
            listOf(
                arrayOf(region, spacing, lower, upper, true, true, true, true),
                arrayOf(region, spacing, lower, upper)
            )
        } else {
            listOf(
                arrayOf(region, spacing, lower, upper, true),
                arrayOf(region, spacing, lower, upper)
            )
        }

        val builder = tryConstruct(builderClass, candidates)
            ?: run {
                // 兜底：先构造 BandDescriptor，再用 descriptor 构造 Builder
                val descriptorClass =
                    Class.forName("android.hardware.radio.RadioManager\$${band.name}BandDescriptor")
                val descriptor = tryConstruct(descriptorClass, candidates)
                    ?: throw IllegalStateException("无法构造 ${band.name} 频段配置")
                tryConstruct(builderClass, listOf(arrayOf(descriptor)))
                    ?: throw IllegalStateException("无法构造 ${band.name} 频段 Builder")
            }
        return builder.javaClass.getMethod("build").invoke(builder)
            ?: throw IllegalStateException("频段配置构建失败")
    }

    private fun tryConstruct(clazz: Class<*>, candidates: List<Array<*>>): Any? {
        for (args in candidates) {
            val types: Array<Class<*>> = args.map { value -> paramType(value) }.toTypedArray()
            runCatching {
                return clazz.getConstructor(*types).newInstance(*args)
            }
        }
        return null
    }

    private fun paramType(value: Any?): Class<*> = when (value) {
        is Int -> Int::class.javaPrimitiveType!!
        is Boolean -> Boolean::class.javaPrimitiveType!!
        is Long -> Long::class.javaPrimitiveType!!
        is Float -> Float::class.javaPrimitiveType!!
        is Double -> Double::class.javaPrimitiveType!!
        else -> value?.javaClass ?: Any::class.java
    }

    private fun intField(clazz: Class<*>, name: String, fallback: Int): Int =
        runCatching { clazz.getField(name).get(null) as Int }.getOrDefault(fallback)

    private fun intOf(target: Any, methodName: String): Int =
        target.javaClass.getMethod(methodName).invoke(target) as Int

    private fun invokeInt(target: Any, methodName: String, value: Int): Any? =
        target.javaClass.getMethod(methodName, Int::class.javaPrimitiveType).invoke(target, value)

    private inner class TunerCallbackHandler : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? = try {
            when (method.name) {
                "onTuneFailure" -> {
                    val code = args?.getOrNull(0)
                    errorListener("调谐失败（状态码 $code），请确认频率合法或射频模块正常")
                }
                "onServiceDied" -> errorListener("系统收音服务断开，请重新打开 LiRadio")
            }
            defaultReturn(method.returnType)
        } catch (t: Throwable) {
            defaultReturn(method.returnType)
        }
    }

    private fun defaultReturn(type: Class<*>?): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        else -> null
    }
}
