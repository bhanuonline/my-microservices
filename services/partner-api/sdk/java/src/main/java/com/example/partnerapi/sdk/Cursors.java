package com.example.partnerapi.sdk;

import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/** Turns cursor-paginated endpoints into lazy streams: pages are fetched as the stream is consumed. */
public final class Cursors {

    private Cursors() {
    }

    /**
     * @param fetch      loads the page after {@code cursor} (null = first page)
     * @param items      items of a page
     * @param nextCursor cursor of the following page, or null on the last page
     * @param <P>        page type
     * @param <T>        item type
     * @return every item of every page, in order
     */
    public static <P, T> Stream<T> stream(Function<String, P> fetch, Function<P, List<T>> items, Function<P, String> nextCursor) {
        Iterator<T> it = new Iterator<>() {
            private Iterator<T> current = List.<T>of().iterator();
            private String cursor;
            private boolean last;

            @Override
            public boolean hasNext() {
                while (!current.hasNext() && !last) {
                    P page = fetch.apply(cursor);
                    current = items.apply(page).iterator();
                    cursor = nextCursor.apply(page);
                    last = cursor == null;
                }
                return current.hasNext();
            }

            @Override
            public T next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return current.next();
            }
        };
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(it, Spliterator.ORDERED | Spliterator.NONNULL), false);
    }
}
