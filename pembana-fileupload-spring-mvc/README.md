# Pembana™ FileUpload for Spring MVC

Use Apache Commons FileUpload 2 with Spring MVC 7 and keep accepting
`MultipartFile` in your controllers. The library adapts the
[Spring Framework 5.3.39 implementation](https://github.com/spring-projects/spring-framework/tree/v5.3.39/spring-web/src/main/java/org/springframework/web/multipart/commons)
under `org.pembana.tools.multipart`. It works with or without Spring Boot.

## When to use CommonsMultipartResolver

[Spring’s standard resolver](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-servlet/multipart.html)
is a good default for ordinary form uploads. Choose Commons when you need
control of the parser.

- **Measure what reaches the application.** A browser can show 100% while a
  [reverse proxy buffers the request](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_request_buffering).
  A server-side listener tells you how many bytes the application has read.
- **Control storage while the upload arrives.** Stage parts in your own store
  or compute a checksum as each item is written. Keep the same MVC bindings.
- **Explain rejected uploads.** When the parser identifies the limit, tell
  someone to shrink a single file or split a batch. The original FileUpload
  exception remains available as the cause.
- **Use the same parsing rules across containers.** Enable multipart PUT
  for replacements, for example, while leaving PATCH to a raw body handler.

## Spring MVC setup

Use Java 21 or later, Spring Framework 7.x and a Jakarta Servlet 6.1 host.
Build this development version from the repository root with
`./mvnw -pl pembana-fileupload-spring-mvc -am clean install`. Add the library
to your MVC application. It brings in the Servlet 6 adapter for FileUpload
`2.0.0-M5`, a milestone release. Keep the Spring modules aligned in your
application and let the container supply the Servlet API.

```xml
<dependency>
    <groupId>org.pembana.tools</groupId>
    <artifactId>pembana-fileupload-spring-mvc</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

Register a bean named `multipartResolver` in the dispatcher’s application
context. This example permits up to 10 MiB per item and 25 MiB for the request.
Configure the singleton before serving requests.

```java
import org.pembana.tools.multipart.CommonsMultipartResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class UploadConfiguration {

    @Bean
    CommonsMultipartResolver multipartResolver() {
        var resolver = new CommonsMultipartResolver();
        resolver.setDefaultEncoding("UTF-8");
        resolver.setMaxUploadSizePerFile(10L * 1024 * 1024);
        resolver.setMaxUploadSize(25L * 1024 * 1024);
        resolver.setMaxInMemorySize(64 * 1024);
        resolver.getFileUpload().setMaxFileCount(32);
        return resolver;
    }
}
```

For example, an MVC controller can bind two files named `images` with
`@RequestParam("images") List<MultipartFile> images` and repeated text fields
with `@RequestParam("tag") List<String> tags`. See the
[working controller](src/it/consumer/src/test/java/example/UploadScenario.java).

**Spring Boot.** The [Spring Boot starter](../pembana-fileupload-spring-boot/README.md)
registers the resolver automatically and applies Boot's multipart settings.

**Manual Boot setup with the MVC library alone.** For an application using Commons throughout, set
`spring.servlet.multipart.enabled=false` and declare the bean above. Boot
can otherwise [register a servlet multipart configuration](https://docs.spring.io/spring-boot/api/java/org/springframework/boot/servlet/autoconfigure/MultipartAutoConfiguration.html)
even with a custom resolver. A parameter lookup can then let the container
consume the body first. Configure Commons limits explicitly. Boot’s
`spring.servlet.multipart.*` settings do not configure this resolver.
Check other servlets that depend on container multipart support before
disabling it globally.

### Methods, limits and encodings

| Setting | Default | Behavior |
| --- | --- | --- |
| `setSupportedMethods` | POST | Replaces the whole list. Use `setSupportedMethods("POST", "PUT")` to enable both. |
| `setResolveLazily` | `false` | Setting it to `true` defers parsing and any failure to first access. |
| `setMaxUploadSize` | `-1` (unlimited) | Limits the declared request size or bytes consumed, including multipart framing. |
| `setMaxUploadSizePerFile` | `-1` (unlimited) | FileUpload M5 applies this to each file and each text field. Zero permits only empty items. |
| `getFileUpload().setMaxFileCount` | `-1` (unlimited) | M5 counts all parsed items. Two files and two text fields count as four. |
| `getFileUpload().setMaxPartHeaderSize` | 512 bytes | Limits the headers of each part. |
| `setDefaultEncoding` | ISO-8859-1 | The request encoding overrides the default. An explicit part charset wins for that field. |
| `setPreserveFilename` | `false` | Strips Unix and Windows directory components. Always generate a trusted destination name. |

Set finite limits appropriate for the application. With unknown content
length, FileUpload can finish at the closing boundary without reading an
epilogue. Enforce limits on the entire wire body at the server or proxy too.
Decoded form fields occupy memory even when their temporary items used disk.

Byte limits raise `MaxUploadSizeExceededException` with the permitted byte
count. An oversized part may have a `FileUploadByteCountLimitException`
cause. Part headers and total request size can share the same exception type,
so use a general size message when uncertain. Item count violations raise
`MultipartException` with a `FileUploadFileCountLimitException` cause.

The method list controls Commons detection. Enforce allowed methods,
authorization and CSRF protection in the application. An excluded request
continues down the chain. MVC multipart arguments and Servlet `Part` access
can still invoke the container parser. For raw uploads, avoid those arguments.

## Progress at the server

Supply a [ProgressListener](https://commons.apache.org/proper/commons-fileupload/commons-fileupload2-core/apidocs/org/apache/commons/fileupload2/core/ProgressListener.html)
with `resolver.setProgressListener(listener)`. Its `update(bytesRead,
contentLength, items)` callback reports cumulative bytes, the expected length
or `-1`, and the current item count. Show bytes when the total is unknown.
Keep callbacks inexpensive and throttle UI updates. Lazy requests that go
unread produce no callbacks.

A shared listener must be thread-safe. The callback has no upload identifier.
For overlapping uploads, give each request a
[request-scoped listener](src/test/java/org/pembana/tools/multipart/SpringIntegrationTests.java)
and correlate it with an application upload ID. Bind the request context
before any early multipart filter that uses this proxy. Report success
only after validation and permanent storage complete.

## Storage and cleanup

The default factory stages each item in memory until its size reaches
10,240 bytes. Use `setMaxInMemorySize` to change that threshold. In M5,
zero writes nonempty items to disk and `-1` creates a file even for an empty
item. The resolver uses the servlet temporary directory when available.
Choose an application-controlled directory with `setUploadTempDir` and a
Spring `FileSystemResource`.

To supply your own storage, inject a thread-safe `FileItemFactory<?>` into
the bean method. For example, this alternative uses a preconfigured disk
factory. The application creates and manages the private directory.

```java
import java.nio.file.Path;
import org.apache.commons.fileupload2.core.DiskFileItemFactory;
import org.apache.commons.fileupload2.core.FileItemFactory;
import org.pembana.tools.multipart.CommonsMultipartResolver;

class UploadStorage {

    static void configure(CommonsMultipartResolver resolver, Path directory) {
        FileItemFactory<?> factory = DiskFileItemFactory.builder()
            .setPath(directory)
            .setThreshold(64 * 1024)
            .get();
        resolver.setFileItemFactory(factory);
    }
}
```

Use either a custom factory or the resolver’s explicit disk settings.
Combining them fails during configuration. Configure storage before
customizing the parser returned by `getFileUpload()`, since storage changes
rebuild it. A custom factory receives **both fields and files**. Its items
must support writing, reading, transfer and deletion. See the
[pathless test implementation](src/test/java/org/pembana/tools/multipart/TestStorage.java).

Fields are released after decoding. FileUpload attempts to delete partial
items on parse failure. The resolver releases all items if conversion fails
and continues cleanup when an individual deletion fails. An item’s
`delete()` must leave any permanent destination intact.
`transferTo(Path)` copies the content. `transferTo(File)` delegates to the
item, which may move it and make later reads unavailable.

### Who releases the files?

Use one owner for each upload.

| Owner | Registration | When temporary files expire |
| --- | --- | --- |
| Spring MVC | Bean named `multipartResolver` | After handling, including the final dispatch of an MVC async request. |
| [MultipartFilter](https://docs.spring.io/spring-framework/docs/current/javadoc-api/org/springframework/web/multipart/support/MultipartFilter.html) | Root bean named `filterMultipartResolver`, or call `filter.setMultipartResolverBeanName("multipartResolver")` for a root bean of that name. A missing bean selects the standard resolver. | When the filter chain returns. Save a copy before handing work to a background task. |
| Standalone caller | `new CommonsMultipartResolver(servletContext)` | Check `isMultipart(request)`, resolve once and call `cleanupMultipart(parsed)` in a `finally` block after successful resolution. |

A filter running before authorization can allocate temporary storage for
unauthenticated users. Handle eager filter errors outside MVC. They can
occur before controller advice is available.

## Multipart resolution and streaming

Suppose a user uploads a large CSV. When can you process its first row?

| | CommonsMultipartResolver | [Apache Streaming API](https://commons.apache.org/proper/commons-fileupload/streaming.html) |
| --- | --- | --- |
| First row | After parsing and staging the request, when MVC binds the file. | As bytes arrive for the CSV part. |
| Access | Spring binds named files and fields. | A handler consumes parts in order through `getItemIterator(request)`. |
| Storage | A factory stages each item. | Your handler decides what to retain. |
| Cleanup | The request owner releases temporary items. | Your handler closes streams and removes partial output. |

Both approaches can report progress. `MultipartFile.getInputStream()` reads
staged data. Lazy resolution only changes when parsing starts. A custom
item can hash incoming bytes while the controller still receives the
completed file.

For a streaming import, give the handler an unconsumed body, for example
through a separate servlet outside multipart filter mappings. Read each
part before advancing the iterator, which discards unread bytes. A buffering
proxy can delay both approaches. This module supplies the MVC resolver.
Use Apache’s iterator directly for the streaming path.

## Migrating from Spring 5.3

Spring removed its Commons integration in 6.0. Change imports for
`CommonsMultipartResolver`, `CommonsFileUploadSupport` and `CommonsMultipartFile`
to `org.pembana.tools.multipart`. Replace `javax.servlet` with `jakarta.servlet`.
There are no classes in Spring’s namespace and no FileUpload 1.x dependency.

- Parser hooks now use `JakartaServletFileUpload<?, ?>`. Factory and item
  hooks accept `FileItemFactory<?>` and `FileItem<?>`. The disk factory is
  immutable. Use a builder or provide another factory implementation.
- `parseFileItems` accepts `List<? extends FileItem<?>>`. The protected
  `MultipartParsingResult` still carries files, values and content types.
  See the [consumer subclass](src/it/consumer/src/test/java/example/UploadScenario.java).
- `CommonsMultipartFile.getBytes()` declares `IOException` as permitted by
  Spring’s interface.
- `CommonsMultipartFile` no longer implements `Serializable`. If you need the
  upload after [request cleanup](#who-releases-the-files), copy it to
  persistent storage with `transferTo(Path)` before the request completes.
  Store a stable identifier for the saved file in the session or job payload.
- Invalid field encodings fail conversion. The resolver releases staged
  items and reports a `MultipartException` with the original cause.

## Project provenance

This module adapts Spring Framework 5.3.39’s Commons FileUpload integration
by Trevor D. Cook and Juergen Hoeller. Pembana imported the original sources
and tests unchanged in two consecutive commits so you can review the port
separately from later enhancements.

| Pembana commit | Change |
| --- | --- |
| `5dbc1d7` | Import the [Spring Framework 5.3.39 sources](https://github.com/spring-projects/spring-framework/tree/v5.3.39/spring-web/src/main/java/org/springframework/web/multipart/commons). |
| `9b6d949` | Import Spring’s [CommonsMultipartResolverTests.java](https://github.com/spring-projects/spring-framework/blob/v5.3.39/spring-web/src/test/java/org/springframework/web/multipart/commons/CommonsMultipartResolverTests.java). |
| `7e0532a` | Port the implementation and tests to Spring Framework 7 and FileUpload 2. |
| `9635aa8` | Correct the [lazy resolution test](src/test/java/org/pembana/tools/multipart/CommonsMultipartResolverTests.java#L150-L181). |
| `420dac7` | Add custom storage, progress callbacks and request cleanup improvements. |

### Test compatibility

Pembana retains all six original test cases by Juergen Hoeller and Arjen
Poutsma. The adapted tests use real multipart bodies and temporary files.

Spring’s [original test helper](https://github.com/spring-projects/spring-framework/blob/v5.3.39/spring-web/src/test/java/org/springframework/web/multipart/commons/CommonsMultipartResolverTests.java#L139-L155)
called `setResolveLazily(false)` when the test requested lazy resolution.
As a result, both application context tests exercised eager parsing.
The corrected test verifies that lazy parsing waits until the first
parameter access and that both modes open the request stream exactly once.

See the [upstream credits](src/main/resources/META-INF/notices/CREDITS.txt)
and the [Apache License 2.0](../LICENSE).
