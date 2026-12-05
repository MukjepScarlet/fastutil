/*
 * Copyright (C) 2026 Sebastiano Vigna
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package it.unimi.dsi.fastutil.io;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Package-private Java&nbsp;8 implementations of the bulk {@link InputStream} methods introduced in
 * Java&nbsp;9&ndash;12 ({@code readAllBytes()}, {@code readNBytes()}, {@code transferTo()} and
 * {@code skipNBytes()}).
 *
 * <p>
 * The methods follow the specification and the default implementations of {@link InputStream}, but
 * they access the stream only through a {@link ByteReader} (usually a method reference such as
 * {@code this::read}), so they honor overridden {@code read(byte[], int, int)} methods of subclasses.
 * The thrown exception type of the reader is propagated, so for streams whose {@code read()} does not
 * throw {@link IOException} no checked exception is declared.
 */
final class InputStreamSupport {
	private InputStreamSupport() {}

	/** The default size of temporary buffers. */
	static final int DEFAULT_BUFFER_SIZE = 8192;

	/** The maximum number of bytes passed to a single {@link OutputStream#write(byte[], int, int)} call. */
	static final int MAX_TRANSFER_SIZE = 128 * 1024;

	/** The maximum size of an array that we try to allocate. */
	static final int MAX_BUFFER_SIZE = it.unimi.dsi.fastutil.Arrays.MAX_ARRAY_SIZE;

	/** A source of bytes with the semantics of {@link InputStream#read(byte[], int, int)}. */
	@FunctionalInterface
	interface ByteReader<E extends Exception> {
		int read(byte[] b, int off, int len) throws E;
	}

	/** Checks a byte-array fragment as specified by {@link InputStream#read(byte[], int, int)}. */
	static void checkFromIndexSize(final byte[] b, final int off, final int len) {
		// When Java 9 becomes the minimum, use Objects#checkFromIndexSize.
		if ((off | len) < 0 || len > b.length - off) throw new IndexOutOfBoundsException("Range [" + off + ", " + off + " + " + len + ") out of bounds for length " + b.length);
	}

	/** Implements {@code InputStream.readNBytes(byte[], int, int)}. */
	static <E extends Exception> int readNBytes(final ByteReader<E> reader, final byte[] b, final int off, final int len) throws E {
		checkFromIndexSize(b, off, len);
		int n = 0;
		while (n < len) {
			final int count = reader.read(b, off + n, len - n);
			if (count < 0) break;
			n += count;
		}
		return n;
	}

	/** Implements {@code InputStream.readNBytes(int)}. */
	static <E extends Exception> byte[] readNBytes(final ByteReader<E> reader, final int len) throws E {
		return readNBytes(reader, len, null, 0, 0);
	}

	/**
	 * Implements {@code InputStream.readNBytes(int)}, starting from a prefix that has already been
	 * consumed from the stream.
	 *
	 * @param reader the source of the bytes following the prefix.
	 * @param len the maximum number of bytes to return, including the prefix.
	 * @param head an array containing the prefix, or {@code null}.
	 * @param headOff the offset of the prefix in {@code head}.
	 * @param headLen the length of the prefix (at most {@code len}).
	 */
	static <E extends Exception> byte[] readNBytes(final ByteReader<E> reader, final int len, final byte[] head, final int headOff, final int headLen) throws E {
		if (len < 0) throw new IllegalArgumentException("len < 0");
		assert headLen <= len;
		byte[] buf = new byte[Math.max(headLen, Math.min(len, DEFAULT_BUFFER_SIZE))];
		if (headLen != 0) System.arraycopy(head, headOff, buf, 0, headLen);
		int n = headLen;
		while (n < len) {
			if (n == buf.length) {
				// Grow geometrically, never beyond len.
				long newLength = Math.min((long)len, Math.max((long)n + DEFAULT_BUFFER_SIZE, 2L * n));
				if (newLength > MAX_BUFFER_SIZE) {
					if (n >= MAX_BUFFER_SIZE) throw new OutOfMemoryError("Required array size too large");
					newLength = MAX_BUFFER_SIZE;
				}
				buf = Arrays.copyOf(buf, (int)newLength);
			}
			final int count = reader.read(buf, n, buf.length - n);
			if (count < 0) break;
			n += count;
		}
		return n == buf.length ? buf : Arrays.copyOf(buf, n);
	}

	/** Implements {@code InputStream.transferTo(OutputStream)}. */
	static <E extends Exception> long transferTo(final ByteReader<E> reader, final OutputStream out) throws IOException, E {
		final byte[] buffer = new byte[DEFAULT_BUFFER_SIZE];
		long transferred = 0;
		int read;
		while ((read = reader.read(buffer, 0, DEFAULT_BUFFER_SIZE)) >= 0) {
			out.write(buffer, 0, read);
			if (transferred < Long.MAX_VALUE) {
				try {
					transferred = Math.addExact(transferred, read);
				} catch (final ArithmeticException ignore) {
					transferred = Long.MAX_VALUE;
				}
			}
		}
		return transferred;
	}

	/** Implements {@code InputStream.skipNBytes(long)} using {@link InputStream#skip(long)} and {@link InputStream#read()}. */
	static void skipNBytes(final InputStream in, long n) throws IOException {
		while (n > 0) {
			final long ns = in.skip(n);
			if (ns > 0 && ns <= n) n -= ns;
			else if (ns == 0) {
				if (in.read() == -1) throw new EOFException();
				n--;
			}
			else throw new IOException("Unable to skip exactly");
		}
	}
}
