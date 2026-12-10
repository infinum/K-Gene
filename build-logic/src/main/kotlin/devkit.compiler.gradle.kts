import com.infinum.kgene.build.config
import com.infinum.kgene.build.substituteKgeneArtifacts
import com.infinum.kgene.build.targetJvm17
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitCompilerConfigExtension

pluginManager.apply("org.jetbrains.kotlin.compiler.plugin.devkit.compiler-plugin")

configure<DevKitCompilerConfigExtension> { config() }

targetJvm17()
substituteKgeneArtifacts()
