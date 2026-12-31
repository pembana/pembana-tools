# Pembana™ FileUpload for Spring Boot

Add the starter to a Spring Boot 4.2 MVC application to use Apache Commons
FileUpload 2 with existing `MultipartFile` controllers. It brings in
[Pembana FileUpload for Spring MVC](../pembana-fileupload-spring-mvc/README.md)
and leaves the choice of servlet container to the application. Use Java 21
or later. The MVC library currently uses FileUpload `2.0.0-M5`, a milestone.

## Getting started

Build the development version from the repository root with
`./mvnw -pl pembana-fileupload-spring-boot -am clean install`. Add the
dependency alongside `spring-boot-starter-webmvc` in your application.

```xml
<dependency>
    <groupId>org.pembana.tools</groupId>
    <artifactId>pembana-fileupload-spring-boot</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

The starter registers a `CommonsMultipartResolver` named `multipartResolver`.
No additional settings are required. If you previously configured Commons
manually, remove `spring.servlet.multipart.enabled=false` and your resolver
bean to let the starter configure it. Move any programmatic settings to the
[extension points](#extension-points) below.

## Configuration

Keep shared settings under `spring.servlet.multipart`. Use
`pembana.fileupload` for Commons options. This example accepts uploads by
POST and PUT and allows up to 25 MiB per request.

```yaml
spring:
  servlet:
    multipart:
      max-file-size: 10MB
      max-request-size: 25MB
      file-size-threshold: 64KB
      resolve-lazily: false

pembana:
  fileupload:
    max-part-count: 32
    max-part-header-size: 512B
    supported-methods: [POST, PUT]
    preserve-filename: false
```

| `spring.servlet.multipart` setting | Default | Effect with Commons |
| --- | --- | --- |
| `enabled` | `true` | Set to `false` to disable both multipart auto-configurations. |
| `max-file-size` | `1MB` | Limit each file or text field. |
| `max-request-size` | `10MB` | Limit the request including multipart framing. |
| `file-size-threshold` | `0B` | Stage nonempty parts on disk immediately. |
| `location` | Servlet temporary directory | Use a dedicated local directory for temporary items. |
| `resolve-lazily` | `false` | Set to `true` to parse on first access. |
| `strict-servlet-compliance` | `false` | Set to `true` to recognize only `multipart/form-data`. |

| `pembana.fileupload` setting | Default | Effect |
| --- | --- | --- |
| `enabled` | `true` | Set to `false` to restore Boot's servlet multipart auto-configuration. |
| `max-part-count` | `100` | Count files and text fields together. Use `-1` for unlimited. |
| `max-part-header-size` | `512B` | Limit the headers of each part. |
| `supported-methods` | `[POST]` | Replace the complete list of recognized HTTP methods. |
| `preserve-filename` | `false` | Set to `true` to keep client-supplied path components. Always choose a trusted destination yourself. |

Method selection controls multipart detection. Enforce endpoint authorization,
allowed methods and request limits separately. See the [MVC guide](../pembana-fileupload-spring-mvc/README.md#methods-limits-and-encodings)
for parser behavior and limitations.

## Extension points

Declare any of the following beans in your application configuration.

- A `ProgressListener` receives the bytes Commons has read. Use a thread-safe
  listener or a request-scoped proxy to keep concurrent uploads separate.
  See [server-side progress](../pembana-fileupload-spring-mvc/README.md#progress-at-the-server).
- A `FileItemFactory<?>` controls storage for files and fields. Leave `location`
  unset and `file-size-threshold` at zero when supplying a factory. The starter
  rejects competing storage settings at startup. See [custom storage and cleanup](../pembana-fileupload-spring-mvc/README.md#storage-and-cleanup).
- `CommonsMultipartResolverCustomizer` beans run in Spring order after the
  starter applies properties, the storage factory and the progress listener.
  For example, this bean sets the fallback encoding for requests without one.

```java
import org.pembana.tools.multipart.autoconfigure.CommonsMultipartResolverCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class UploadConfiguration {

    @Bean
    CommonsMultipartResolverCustomizer uploadEncoding() {
        return resolver -> resolver.setDefaultEncoding("UTF-8");
    }
}
```

## Parser ownership and opting out

Boot normally creates a `MultipartConfigElement` independently of the resolver.
An early servlet parameter lookup can then consume the body before Commons
reads it. The starter filters out Boot's `MultipartAutoConfiguration` during
auto-configuration discovery and binds `MultipartProperties` directly.

**Historical context.** [Spring Boot 2.7.18](https://github.com/spring-projects/spring-boot/blob/0c8b382d42db22b92efcf47000d0ff9ef4971629/spring-boot-project/spring-boot-autoconfigure/src/main/java/org/springframework/boot/autoconfigure/web/servlet/MultipartAutoConfiguration.java#L65-L77)
skipped creating a `MultipartConfigElement` when the application supplied
Spring Framework’s `CommonsMultipartResolver`. Applications configured the
resolver themselves. This starter uses an independent implementation for
Boot 4 that also registers and configures the Commons resolver by default.

- Set `pembana.fileupload.enabled=false` or exclude
  `CommonsMultipartAutoConfiguration` to use Boot's normal servlet parsing.
  This also applies if you declare a `StandardServletMultipartResolver` and
  want Boot to configure the servlet for it.
- If you supply a `MultipartResolver`, the starter leaves it untouched.
  Properties and customizers apply only to the resolver the starter creates.
  The import filter runs before bean discovery, so supplying a resolver alone
  does not restore Boot's servlet configuration.
- Application-defined `MultipartConfigElement` beans remain active. Check
  servlet registrations and filters for competing reads, especially if other
  servlets use `getParts()`. Applications needing different parsers per
  servlet can use the [manual MVC setup](../pembana-fileupload-spring-mvc/README.md#spring-mvc-setup).

For direct streaming to a destination, see the [streaming comparison](../pembana-fileupload-spring-mvc/README.md#multipart-resolution-and-streaming).
