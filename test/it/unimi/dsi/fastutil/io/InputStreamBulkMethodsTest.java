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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.Assume;
import org.junit.Test;

/** Tests for the Java 9+ bulk methods (readAllBytes(), readNBytes(), transferTo(), skipNBytes()). */
public class InputStreamBulkMethodsTest {

	/** A source returning at most three bytes per read, to exercise partial reads. */
	private static final class StingyInputStream extends ByteArrayInputStream {
		StingyInputStream(final byte[] a) {
			super(a);
		}

		@Override
		public synchronized int read(final byte[] b, final int off, final int len) {
			return super.read(b, off, Math.min(len, 3));
		}

		@Override
		public synchronized long skip(final long n) {
			return super.skip(Math.min(n, 2));
		}
	}

	private interface Factory {
		InputStream create(byte[] data);
	}

	private static final byte[] DATA = new byte[100_000];
	static {
		new Random(0).nextBytes(DATA);
	}

	/** Factories producing streams whose content is exactly the given array. */
	private static List<Factory> factories() {
		final List<Factory> f = new ArrayList<>();
		f.add(d -> new FastByteArrayInputStream(d));
		f.add(d -> {
			// Content in the middle of a larger array.
			final byte[] a = new byte[d.length + 10];
			System.arraycopy(d, 0, a, 5, d.length);
			return new FastByteArrayInputStream(a, 5, d.length);
		});
		f.add(d -> new FastMultiByteArrayInputStream(d));
		f.add(d -> {
			try {
				return new FastMultiByteArrayInputStream(new ByteArrayInputStream(d), d.length);
			} catch (final IOException e) {
				throw new RuntimeException(e);
			}
		});
		for (final int bufferSize : new int[] { 1, 7, 8192 }) {
			f.add(d -> new FastBufferedInputStream(new ByteArrayInputStream(d), bufferSize));
			f.add(d -> new FastBufferedInputStream(new StingyInputStream(d), bufferSize));
		}
		return f;
	}

	// Typed dispatch, so that the test compiles against Java 8.

	private static byte[] readAllBytes(final InputStream s) throws IOException {
		if (s instanceof FastByteArrayInputStream) return ((FastByteArrayInputStream)s).readAllBytes();
		if (s instanceof FastMultiByteArrayInputStream) return ((FastMultiByteArrayInputStream)s).readAllBytes();
		return ((FastBufferedInputStream)s).readAllBytes();
	}

	private static byte[] readNBytes(final InputStream s, final int len) throws IOException {
		if (s instanceof FastByteArrayInputStream) return ((FastByteArrayInputStream)s).readNBytes(len);
		if (s instanceof FastMultiByteArrayInputStream) return ((FastMultiByteArrayInputStream)s).readNBytes(len);
		return ((FastBufferedInputStream)s).readNBytes(len);
	}

	private static int readNBytes(final InputStream s, final byte[] b, final int off, final int len) throws IOException {
		if (s instanceof FastByteArrayInputStream) return ((FastByteArrayInputStream)s).readNBytes(b, off, len);
		if (s instanceof FastMultiByteArrayInputStream) return ((FastMultiByteArrayInputStream)s).readNBytes(b, off, len);
		return ((FastBufferedInputStream)s).readNBytes(b, off, len);
	}

	private static long transferTo(final InputStream s, final ByteArrayOutputStream out) throws IOException {
		if (s instanceof FastByteArrayInputStream) return ((FastByteArrayInputStream)s).transferTo(out);
		if (s instanceof FastMultiByteArrayInputStream) return ((FastMultiByteArrayInputStream)s).transferTo(out);
		return ((FastBufferedInputStream)s).transferTo(out);
	}

	private static void skipNBytes(final InputStream s, final long n) throws IOException {
		if (s instanceof FastByteArrayInputStream) ((FastByteArrayInputStream)s).skipNBytes(n);
		else if (s instanceof FastMultiByteArrayInputStream) ((FastMultiByteArrayInputStream)s).skipNBytes(n);
		else ((FastBufferedInputStream)s).skipNBytes(n);
	}

	private static void readFully(final InputStream s, final byte[] b) throws IOException {
		int n = 0;
		while (n < b.length) {
			final int r = s.read(b, n, b.length - n);
			if (r < 0) throw new EOFException();
			n += r;
		}
	}

	private static long position(final InputStream s) throws IOException {
		return ((MeasurableStream)s).position();
	}

	@Test
	public void testReadAllBytes() throws IOException {
		for (final Factory f : factories()) {
			for (final int prefix : new int[] { 0, 1, 1000, DATA.length - 1, DATA.length }) {
				final InputStream s = f.create(DATA);
				readFully(s, new byte[prefix]);
				assertArrayEquals(Arrays.copyOfRange(DATA, prefix, DATA.length), readAllBytes(s));
				assertEquals(DATA.length, position(s));
				// At the end of the stream we get an empty array, and the stream is not closed.
				assertEquals(0, readAllBytes(s).length);
				assertEquals(0, readAllBytes(s).length);
				assertEquals(-1, s.read());
			}
			assertEquals(0, readAllBytes(f.create(new byte[0])).length);
		}
	}

	@Test
	public void testReadNBytesInt() throws IOException {
		for (final Factory f : factories()) {
			final InputStream s = f.create(DATA);
			assertEquals(0, readNBytes(s, 0).length);
			assertArrayEquals(Arrays.copyOfRange(DATA, 0, 10), readNBytes(s, 10));
			assertArrayEquals(Arrays.copyOfRange(DATA, 10, 20_010), readNBytes(s, 20_000));
			assertEquals(20_010, position(s));
			assertArrayEquals(Arrays.copyOfRange(DATA, 20_010, DATA.length), readNBytes(s, Integer.MAX_VALUE));
			assertEquals(0, readNBytes(s, 5).length);
			try {
				readNBytes(f.create(DATA), -1);
				fail();
			} catch (final IllegalArgumentException expected) {}
		}
	}

	@Test
	public void testReadNBytesArray() throws IOException {
		for (final Factory f : factories()) {
			final InputStream s = f.create(DATA);
			final byte[] b = new byte[DATA.length + 20];
			assertEquals(0, readNBytes(s, b, 3, 0));
			assertEquals(1000, readNBytes(s, b, 3, 1000));
			assertArrayEquals(Arrays.copyOfRange(DATA, 0, 1000), Arrays.copyOfRange(b, 3, 1003));
			// Asking for more than available returns exactly the remaining bytes.
			assertEquals(DATA.length - 1000, readNBytes(s, b, 10, DATA.length + 10));
			assertArrayEquals(Arrays.copyOfRange(DATA, 1000, DATA.length), Arrays.copyOfRange(b, 10, 10 + DATA.length - 1000));
			// At the end of the stream we get 0, not -1.
			assertEquals(0, readNBytes(s, b, 0, 10));
			assertEquals(0, readNBytes(s, b, 0, 0));

			for (final int[] bad : new int[][] { { -1, 1 }, { 0, -1 }, { 0, b.length + 1 }, { b.length, 1 }, { 1, Integer.MAX_VALUE } }) {
				try {
					readNBytes(f.create(DATA), b, bad[0], bad[1]);
					fail(Arrays.toString(bad));
				} catch (final IndexOutOfBoundsException expected) {}
			}
		}
	}

	@Test
	public void testTransferTo() throws IOException {
		for (final Factory f : factories()) {
			for (final int prefix : new int[] { 0, 1, 1000, DATA.length }) {
				final InputStream s = f.create(DATA);
				readFully(s, new byte[prefix]);
				final ByteArrayOutputStream out = new ByteArrayOutputStream();
				assertEquals(DATA.length - prefix, transferTo(s, out));
				assertArrayEquals(Arrays.copyOfRange(DATA, prefix, DATA.length), out.toByteArray());
				assertEquals(DATA.length, position(s));
				assertEquals(-1, s.read());
				assertEquals(0, transferTo(s, out));
			}
			try {
				transferTo(f.create(DATA), null);
				fail();
			} catch (final NullPointerException expected) {}
		}
	}

	@Test
	public void testSkipNBytes() throws IOException {
		for (final Factory f : factories()) {
			final InputStream s = f.create(DATA);
			skipNBytes(s, 0);
			skipNBytes(s, -5);
			assertEquals(0, position(s));
			skipNBytes(s, 10);
			assertEquals(DATA[10] & 0xFF, s.read());
			skipNBytes(s, 20_000);
			assertEquals(20_011, position(s));
			assertEquals(DATA[20_011] & 0xFF, s.read());
			skipNBytes(s, DATA.length - 20_012);
			assertEquals(DATA.length, position(s));
			assertEquals(-1, s.read());

			final InputStream t = f.create(DATA);
			skipNBytes(t, 5);
			try {
				skipNBytes(t, DATA.length);
				fail();
			} catch (final EOFException expected) {}
			assertEquals(-1, t.read());
		}
	}

	/** Subclasses overriding read(byte[], int, int) must not be bypassed by the bulk methods. */
	@Test
	public void testSubclassesAreNotBypassed() throws IOException {
		final byte[] data = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10 };
		final byte[] expected = new byte[data.length];
		for (int i = 0; i < data.length; i++) expected[i] = (byte)(data[i] ^ 0x55);

		final List<Factory> subclasses = new ArrayList<>();
		subclasses.add(d -> new FastByteArrayInputStream(d) {
			@Override
			public int read(final byte[] b, final int off, final int len) {
				final int r = super.read(b, off, len);
				for (int i = 0; i < r; i++) b[off + i] ^= 0x55;
				return r;
			}
		});
		subclasses.add(d -> new FastMultiByteArrayInputStream(d) {
			@Override
			public int read(final byte[] b, final int off, final int len) {
				final int r = super.read(b, off, len);
				for (int i = 0; i < r; i++) b[off + i] ^= 0x55;
				return r;
			}
		});
		subclasses.add(d -> new FastBufferedInputStream(new ByteArrayInputStream(d), 4) {
			@Override
			public int read(final byte[] b, final int off, final int len) throws IOException {
				final int r = super.read(b, off, len);
				for (int i = 0; i < r; i++) b[off + i] ^= 0x55;
				return r;
			}
		});

		for (final Factory f : subclasses) {
			assertArrayEquals(expected, readAllBytes(f.create(data)));
			assertArrayEquals(Arrays.copyOf(expected, 3), readNBytes(f.create(data), 3));
			final byte[] b = new byte[data.length];
			assertEquals(data.length, readNBytes(f.create(data), b, 0, b.length));
			assertArrayEquals(expected, b);
			final ByteArrayOutputStream out = new ByteArrayOutputStream();
			assertEquals(data.length, transferTo(f.create(data), out));
			assertArrayEquals(expected, out.toByteArray());
		}
	}

	private static Method inputStreamMethod(final String name, final Class<?>... types) {
		try {
			return InputStream.class.getMethod(name, types);
		} catch (final NoSuchMethodException e) {
			return null;
		}
	}

	private static Object invoke(final Method m, final InputStream s, final Object... args) throws Throwable {
		try {
			return m.invoke(s, args);
		} catch (final InvocationTargetException e) {
			throw e.getCause();
		}
	}

	/**
	 * On Java 9+ (12+ for skipNBytes()), invoking the {@link InputStream} methods must dispatch to
	 * our implementations. The test uses reflection, so it compiles against Java 8, and it is
	 * skipped when the methods do not exist.
	 */
	@Test
	public void testInputStreamMethodsAreOverridden() throws Throwable {
		final Method readAllBytes = inputStreamMethod("readAllBytes");
		Assume.assumeTrue("InputStream.readAllBytes() requires Java 9+", readAllBytes != null);
		final Method readNBytesArray = inputStreamMethod("readNBytes", byte[].class, int.class, int.class);
		final Method transferTo = inputStreamMethod("transferTo", java.io.OutputStream.class);
		final Method readNBytesInt = inputStreamMethod("readNBytes", int.class); // Java 11+
		final Method skipNBytes = inputStreamMethod("skipNBytes", long.class); // Java 12+

		for (final Class<?> c : new Class<?>[] { FastByteArrayInputStream.class, FastMultiByteArrayInputStream.class, FastBufferedInputStream.class }) {
			assertSame(c, c.getMethod("readAllBytes").getDeclaringClass());
			// The method found through InputStream must be overridden by our class.
			for (final Method m : new Method[] { readAllBytes, readNBytesArray, transferTo, readNBytesInt, skipNBytes }) {
				if (m == null) continue;
				assertSame(c + "." + m.getName(), c, c.getMethod(m.getName(), m.getParameterTypes()).getDeclaringClass());
			}
		}

		for (final Factory f : factories()) {
			InputStream s = f.create(DATA);
			assertArrayEquals(DATA, (byte[])invoke(readAllBytes, s));

			s = f.create(DATA);
			final byte[] b = new byte[10];
			assertEquals(Integer.valueOf(10), invoke(readNBytesArray, s, b, 0, 10));
			assertArrayEquals(Arrays.copyOf(DATA, 10), b);

			final ByteArrayOutputStream out = new ByteArrayOutputStream();
			assertEquals(Long.valueOf(DATA.length - 10), invoke(transferTo, s, out));
			assertArrayEquals(Arrays.copyOfRange(DATA, 10, DATA.length), out.toByteArray());

			if (readNBytesInt != null) {
				s = f.create(DATA);
				assertArrayEquals(Arrays.copyOf(DATA, 7), (byte[])invoke(readNBytesInt, s, 7));
			}
			if (skipNBytes != null) {
				s = f.create(DATA);
				invoke(skipNBytes, s, 5L);
				assertEquals(DATA[5] & 0xFF, s.read());
				try {
					invoke(skipNBytes, s, (long)DATA.length);
					fail();
				} catch (final EOFException expected) {}
			}
		}
		assertTrue(true);
	}
}
