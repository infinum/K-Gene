import com.infinum.kgene.build.config
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitCompilerConfigExtension

pluginManager.apply("org.jetbrains.kotlin.compiler.plugin.devkit.compiler-plugin")

configure<DevKitCompilerConfigExtension> { config() }
