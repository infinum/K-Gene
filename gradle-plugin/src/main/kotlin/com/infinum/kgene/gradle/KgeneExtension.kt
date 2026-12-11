package com.infinum.kgene.gradle

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

public abstract class KgeneExtension {
    public abstract val operators: Property<String>
    public abstract val fullMatrix: Property<Boolean>
    public abstract val timeoutFloor: Property<Long>
    public abstract val excludeCalls: ListProperty<String>
    public abstract val excludeFunctions: ListProperty<String>
    public abstract val excludeAnnotations: ListProperty<String>
    public abstract val rules: RegularFileProperty
    public abstract val customSources: DirectoryProperty
    public abstract val mutateGenerated: Property<Boolean>
    public abstract val androidVariant: Property<String>
}
