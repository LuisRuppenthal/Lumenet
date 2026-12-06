package br.com.lumenet.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class StaticAssetsSecurityTest {

    private static final Path STATIC_DIRECTORY = Path.of(
            "src", "main", "resources", "static"
    );
    private static final List<String> PROHIBITED_PATTERNS = List.of(
            "innerHTML",
            "outerHTML",
            "insertAdjacentHTML",
            "document.write",
            "eval",
            "localStorage",
            "sessionStorage",
            "document.cookie"
    );
    private static final Pattern SCRIPT_WITHOUT_SOURCE =
            Pattern.compile("(?is)<script\\b(?![^>]*\\bsrc\\s*=)[^>]*>");
    private static final Pattern SCRIPT_WITH_INLINE_CONTENT =
            Pattern.compile("(?is)<script\\b[^>]*>(?!\\s*</script\\s*>)[\\s\\S]*?</script\\s*>");
    private static final Pattern STYLE_ELEMENT =
            Pattern.compile("(?is)<style\\b");
    private static final Pattern STYLE_ATTRIBUTE =
            Pattern.compile("(?is)\\sstyle\\s*=");

    @Test
    void staticAssetsDoNotUseDangerousPatternsOrInlineScriptsAndStyles()
            throws IOException {
        try (var files = Files.walk(STATIC_DIRECTORY)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String contents = Files.readString(file, StandardCharsets.UTF_8);
                for (String pattern : PROHIBITED_PATTERNS) {
                    assertFalse(
                            contents.contains(pattern),
                            () -> file + " contém o padrão proibido " + pattern
                    );
                }
                assertFalse(
                        SCRIPT_WITHOUT_SOURCE.matcher(contents).find(),
                        () -> file + " contém script inline"
                );
                assertFalse(
                        SCRIPT_WITH_INLINE_CONTENT.matcher(contents).find(),
                        () -> file + " contém conteúdo de script inline"
                );
                assertFalse(
                        STYLE_ELEMENT.matcher(contents).find(),
                        () -> file + " contém elemento style inline"
                );
                assertFalse(
                        STYLE_ATTRIBUTE.matcher(contents).find(),
                        () -> file + " contém atributo style inline"
                );
            }
        }
    }
}
