/*
 * Copyright (C) 2005-2024 Sebastiano Vigna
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

import java.io.DataInputStream;
import java.io.IOException;
import java.io.ObjectInput;
import java.io.ObjectInputStream;
import java.io.OutputStream;
import java.io.UTFDataFormatException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Objects;

/**
 * Simple, fast and repositionable byte-array input stream with built-in {@link java.io.ObjectInput}
 * support.
 *
 * <p>
 * <strong>Warning</strong>: this class implements the correct semantics of
 * {@link #read(byte[], int, int)} as described in {@link java.io.InputStream}. The implementation
 * given in {@link java.io.ByteArrayInputStream} is broken, but it will never be fixed because it's
 * too late.
 *
 * @author Sebastiano Vigna
 */
public class FastByteArrayInputStream extends MeasurableInputStream implements RepositionableStream, ObjectInput {

	/** The array backing the input stream. */
	public byte[] array;

	/** The first valid entry. */
	public int offset;

	/** The number of valid bytes in {@link #array} starting from {@link #offset}. */
	public int length;

	/** The current position as a distance from {@link #offset}. */
	protected int position;

	/** The current mark as a position, or -1 if no mark exists. */
	private int mark;

	/** Creates a new array input stream using a given array fragment.
	 *
	 * @param array the backing array.
	 * @param offset the first valid entry of the array.
	 * @param length the number of valid bytes.
	 */
	public FastByteArrayInputStream(final byte[] array, final int offset, final int length) {
		this.array = array;
		this.offset = offset;
		this.length = Math.min(length, array.length - offset);
	}

	/** Creates a new array input stream using a given array.
	 *
	 * @param array the backing array.
	 */
	public FastByteArrayInputStream(final byte[] array) {
		this(array, 0, array.length);
	}

	@Override
	public boolean markSupported() {
		return true;
	}

	@Override
	public void reset() {
		position = mark;
	}

	/** Closing a fast byte array input stream has no effect. */
	@Override
	public void close() {}

	@Override
	public void mark(final int dummy) {
		mark = position;
	}

	@Override
	public int available() {
		return length - position;
	}

	@Override
	public long skip(long n) {
		if (n <= 0) return 0;
		if (n <= length - position) {
			position += (int)n;
			return n;
		}
		n = length - position;
		position = length;
		return n;
	}

	@Override
	public int read() {
		if (length == position) return -1;
		return array[offset + position++] & 0xFF;
	}

	/** Reads bytes from this byte-array input stream as
	 * specified in {@link java.io.InputStream#read(byte[], int, int)}.
	 * Note that the implementation given in {@link java.io.ByteArrayInputStream#read(byte[], int, int)}
	 * will return -1 on a zero-length read at EOF, contrarily to the specification. We won't.
	 */

	@Override
	public int read(final byte[] b, final int offset, final int length) {
		if (this.length == this.position) return length == 0 ? 0 : -1;
		final int n = Math.min(length, this.length - this.position);
		System.arraycopy(array, this.offset + this.position, b, offset, n);
		this.position += n;
		return n;
	}

	@Override
	public long position() {
		return position;
	}

	@Override
	public void position(final long newPosition) {
		position = (int)Math.min(newPosition, length);
	}

	@Override
	public long length() {
		return length;
	}

	@Override
	public int read (final byte[] b) {
		return read(b, 0, b.length);
	}

	/**
	 * Reads all remaining bytes from this stream.
	 *
	 * <p>
	 * This method overrides {@code InputStream.readAllBytes()} on Java&nbsp;9+, but it is available
	 * on Java&nbsp;8, too. Contrarily to the {@link java.io.InputStream} method, it does not throw
	 * {@link IOException}. At the end of the stream, it returns an empty array.
	 *
	 * @return a new array containing the remaining bytes of this stream.
	 */
	public byte[] readAllBytes() {
		return readNBytes(Integer.MAX_VALUE);
	}

	/**
	 * Reads up to a specified number of bytes from this stream.
	 *
	 * <p>
	 * This method overrides {@code InputStream.readNBytes(int)} on Java&nbsp;11+, but it is
	 * available on Java&nbsp;8, too. Contrarily to the {@link java.io.InputStream} method, it does
	 * not throw {@link IOException}.
	 *
	 * @param len the maximum number of bytes to read.
	 * @return a new array containing the bytes read (possibly empty).
	 * @throws IllegalArgumentException if {@code len} is negative.
	 */
	public byte[] readNBytes(final int len) {
		if (len < 0) throw new IllegalArgumentException("len < 0");
		// Subclasses might override read(byte[], int, int): do not bypass it.
		if (getClass() != FastByteArrayInputStream.class) return InputStreamSupport.readNBytes(this::read, len);
		final int n = Math.min(len, this.length - this.position);
		final int from = this.offset + this.position;
		final byte[] result = Arrays.copyOfRange(array, from, from + n);
		this.position += n;
		return result;
	}

	/**
	 * Reads the requested number of bytes from this stream into the given byte array.
	 *
	 * <p>
	 * This method overrides {@code InputStream.readNBytes(byte[], int, int)} on Java&nbsp;9+, but
	 * it is available on Java&nbsp;8, too. It has the same effect of
	 * {@link #read(byte[], int, int)}, except that zero is returned instead of -1 at the end of the
	 * stream.
	 *
	 * @param b the destination array.
	 * @param off the first position of {@code b} to fill.
	 * @param len the maximum number of bytes to read.
	 * @return the number of bytes actually read (possibly zero).
	 * @throws IndexOutOfBoundsException if {@code off} or {@code len} are negative, or if
	 *             {@code len} is greater than {@code b.length - off}.
	 */
	public int readNBytes(final byte[] b, final int off, final int len) {
		return InputStreamSupport.readNBytes(this::read, b, off, len);
	}

	/**
	 * Writes all remaining bytes of this stream to the given output stream.
	 *
	 * <p>
	 * This method overrides {@code InputStream.transferTo(OutputStream)} on Java&nbsp;9+, but it is
	 * available on Java&nbsp;8, too. The bytes are written directly from the backing array. On
	 * return, this stream is at its end.
	 *
	 * @param out the output stream.
	 * @return the number of bytes transferred.
	 * @throws IOException if an I/O error occurs while writing to {@code out}.
	 */
	public long transferTo(final OutputStream out) throws IOException {
		Objects.requireNonNull(out, "out");
		if (getClass() != FastByteArrayInputStream.class) return InputStreamSupport.transferTo(this::read, out);
		long transferred = 0;
		while (this.position < this.length) {
			final int n = Math.min(this.length - this.position, InputStreamSupport.MAX_TRANSFER_SIZE);
			out.write(array, this.offset + this.position, n);
			this.position += n;
			transferred += n;
		}
		return transferred;
	}

	/**
	 * Skips exactly the given number of bytes.
	 *
	 * <p>
	 * This method overrides {@code InputStream.skipNBytes(long)} on Java&nbsp;12+, but it is
	 * available on Java&nbsp;8, too. If {@code n} is zero or negative, no bytes are skipped.
	 *
	 * @param n the number of bytes to skip.
	 * @throws java.io.EOFException if the end of the stream is reached before skipping {@code n}
	 *             bytes; in this case, the stream is left at its end.
	 */
	public void skipNBytes(final long n) throws IOException {
		InputStreamSupport.skipNBytes(this, n);
	}

	public int peek() {
		if (length <= position()) return -1;
		return array[(int)(offset + position())] & 0xFF;
	}


	@Override
	public void readFully (final byte[] b) {
		read(b);
	}

	@Override
	public void readFully (final byte[] b, final int off, final int len) {
		read(b, off, len);
	}

	@Override
	public int skipBytes (final int n) {
		return (int) skip(n);
	}

	@Override
	public boolean readBoolean () {
		return read() != 0;
	}

	@Override
	public byte readByte () {
		return (byte) read();
	}

	@Override
	public int readUnsignedByte () {
		return read() & 0xFF;
	}

	@Override
	public short readShort() {
		return (short)((read() << 8)|(read() & 0xFF));
	}

	@Override
	public int readUnsignedShort() {
		return ((read() & 0xFF) << 8)|(read() & 0xFF);
	}

	@Override
	public char readChar() {
		return (char)(((read() & 0xFF) << 8)|(read() & 0xFF));
	}

	@Override
	public int readInt() {
		return read() << 24 | ((read() & 0xFF) << 16) | ((read() & 0xFF) << 8) | (read() & 0xFF);
	}

	@Override
	public long readLong () {
		return (long) readInt() << 32 | (readInt() & 0xFFFF_FFFFL);
	}

	@Override
	public float readFloat () {
		return Float.intBitsToFloat(readInt());
	}

	@Override
	public double readDouble () {
		return Double.longBitsToDouble(readLong());
	}

	@Override  @Deprecated
	public String readLine () {
		final StringBuilder sb = new StringBuilder(99);
loop:
		for (int c;;){
			switch (c = read()){
			case -1:
				break loop;// eof

			case '\n':
				return sb.toString();
			case '\r':
				if (peek() == '\n'){
					read();
				}
				return sb.toString();

			default:
				sb.append((char) c);
			}
		}
		return sb.length() == 0 ? null : sb.toString();
	}

	@Override
	public String readUTF () throws UTFDataFormatException {
		try {
			return available() > 0 ? DataInputStream.readUTF(this) : null;
		} catch (final UTFDataFormatException badBinaryFormatting){
			throw badBinaryFormatting;
		} catch (final IOException e){
			throw new UncheckedIOException("readUTF @ "+this, e);
		}
	}

	/// not efficient! Only added to support custom {@link java.io.Externalizable}
	@Override
	public Object readObject () throws ClassNotFoundException, IOException {
		try (ObjectInputStream ois = new ObjectInputStream(this)){
			return ois.readObject();
		}
	}
}