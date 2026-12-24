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

package org.dbunit.util.fileloader;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;

/**
 * The URL of a classpath resource that records whether its reader closes the stream it opened.
 *
 * @author Jeff Jensen
 * @since 3.7.0
 */
class StreamCloseRecordingUrl
{
    private final URL url;
    private boolean streamClosed = false;

    StreamCloseRecordingUrl(final String resource) throws MalformedURLException
    {
        final URL source = getClass().getResource(resource);
        url = new URL(null, "tracked:" + resource, new RecordingStreamHandler(source));
    }

    URL getUrl()
    {
        return url;
    }

    boolean isStreamClosed()
    {
        return streamClosed;
    }

    private class RecordingStreamHandler extends URLStreamHandler
    {
        private final URL source;

        RecordingStreamHandler(final URL source)
        {
            this.source = source;
        }

        @Override
        protected URLConnection openConnection(final URL requestedUrl)
        {
            return new URLConnection(requestedUrl)
            {
                @Override
                public void connect()
                {
                    // the stream opens in getInputStream()
                }

                @Override
                public InputStream getInputStream() throws IOException
                {
                    return new RecordingInputStream(source.openStream());
                }
            };
        }
    }

    private class RecordingInputStream extends FilterInputStream
    {
        RecordingInputStream(final InputStream in)
        {
            super(in);
        }

        @Override
        public void close() throws IOException
        {
            streamClosed = true;
            super.close();
        }
    }
}
