# framework-api-processor

The annotation processor that writes the `JsonCodec` of each record marked `@JsonRecord` ([framework-api](../br.com.wdc.framework.api/README.md)) while the record's module compiles ([ADR 0134](../../../docs/adr/0134-a-records-codec-is-generated-from-its-components.md)). The codec is a class of the record's package, named after its enclosing types and its own name followed by `Codec` (`ProductStructs.ProductItem` → `ProductStructsProductItemCodec`). Its code is plain Java, with no reflection, so it compiles to TeaVM like a codec written by hand. It goes to `target/generated-sources/annotations` and is not committed.

A module that declares records takes it as a `provided` dependency, and has javac run the processors of the classpath, which it does not do by default from JDK 23 on:

```xml
<dependency>
    <groupId>io.github.mrcdom.wdc.java</groupId>
    <artifactId>framework-api-processor</artifactId>
    <scope>provided</scope>
</dependency>

<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-compiler-plugin</artifactId>
    <configuration>
        <proc>full</proc>
    </configuration>
</plugin>
```

What the codec writes and reads, and a component's rules (`@JsonField`: `required`, `name`, `omitNull`, `nullable`), are in the javadoc of `JsonRecord` and in [Writing an action](../docs/actions-guide.md). It depends on nothing beyond the JDK. Its tests are in framework-api (`JsonRecordTest`, `JsonRecordProcessorTest`), which uses it.
