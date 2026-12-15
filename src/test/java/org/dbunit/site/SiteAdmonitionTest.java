/*
 *
 * The DbUnit Database Testing Framework
 * Copyright (C)2002-2026, DbUnit.org
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place, Suite 330, Boston, MA  02111-1307  USA
 *
 */
package org.dbunit.site;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Keeps admonitions out of the AsciiDoc sources of the site's pages.
 *
 * <p>The Doxia Asciidoctor bridge that renders the site leaves an admonition paragraph or block
 * (NOTE, TIP, IMPORTANT, WARNING, or CAUTION) out of the page, text and all, and only logs a
 * "Fallback behaviour for node: admonition" warning. The test runs with the unit tests, so a page
 * that brings one back fails the build of its branch, while the site itself is only built and
 * published after a merge.
 */
class SiteAdmonitionTest
{
    private static final Path PAGES = Paths.get("src", "site", "asciidoc");
    private static final String KINDS = "(?:NOTE|TIP|IMPORTANT|WARNING|CAUTION)";
    private static final Pattern ADMONITION =
            Pattern.compile("^(?:" + KINDS + ": |\\[" + KINDS + "\\]\\s*$)");
    // Listing, literal, passthrough, and comment blocks show their lines as text.
    private static final Pattern VERBATIM_DELIMITER =
            Pattern.compile("^(?:-{4,}|\\.{4,}|\\+{4,}|/{4,})\\s*$");

    @Test
    void testAsciiDocSources_anyPage_hasNoAdmonition() throws IOException
    {
        assertThat(PAGES)
                .as("The pages under src/site/asciidoc must be found; run the tests from the"
                        + " project base directory.")
                .isDirectory();

        final List<String> admonitions = new ArrayList<>();
        for (final Path page : pages())
        {
            admonitions.addAll(admonitionsOf(page));
        }

        assertThat(admonitions)
                .as("The site leaves an admonition out of its page, text and all: write it as a"
                        + " plain paragraph that starts with a label such as *Note:* or *Tip:*.")
                .isEmpty();
    }

    private List<Path> pages() throws IOException
    {
        try (Stream<Path> files = Files.walk(PAGES))
        {
            return files.filter(file -> file.toString().endsWith(".adoc")).sorted()
                    .collect(Collectors.toList());
        }
    }

    private List<String> admonitionsOf(final Path page) throws IOException
    {
        final String name = page.toString().replace('\\', '/');
        final List<String> lines = Files.readAllLines(page, StandardCharsets.UTF_8);
        final List<String> admonitions = new ArrayList<>();
        String openDelimiter = null;
        for (int index = 0; index < lines.size(); index++)
        {
            final String line = lines.get(index);
            if (openDelimiter == null)
            {
                if (VERBATIM_DELIMITER.matcher(line).matches())
                {
                    openDelimiter = line.trim();
                }
                else if (ADMONITION.matcher(line).find())
                {
                    admonitions.add(name + ":" + (index + 1) + ": " + line);
                }
            }
            else if (line.trim().equals(openDelimiter))
            {
                openDelimiter = null;
            }
        }
        return admonitions;
    }
}
