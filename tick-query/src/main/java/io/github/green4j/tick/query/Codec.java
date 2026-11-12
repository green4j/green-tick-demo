package io.github.green4j.tick.query;

import com.epam.deltix.qsrv.hf.pub.TypeLoaderImpl;
import com.epam.deltix.qsrv.hf.pub.codec.BoundDecoder;
import com.epam.deltix.qsrv.hf.pub.codec.CodecFactory;
import com.epam.deltix.qsrv.hf.pub.md.RecordClassDescriptor;
import com.epam.deltix.util.memory.MemoryDataInput;

/**
 * A TimeBase codec: the bytes TimeBase keeps a message as, back into the message. It decodes into one reused
 * message, so one codec is for one thread.
 */
final class Codec<T> {
    private final BoundDecoder decoder;
    private final MemoryDataInput input = new MemoryDataInput();

    Codec(final RecordClassDescriptor type) {
        decoder = CodecFactory.COMPILED.createFixedBoundDecoder(new TypeLoaderImpl(Codec.class.getClassLoader()), type);
    }

    @SuppressWarnings("unchecked") // the type it was created for
    T decode(final byte[] bytes, final int offset, final int length) {
        input.setBytes(bytes, offset, length);
        return (T) decoder.decode(input);
    }
}
