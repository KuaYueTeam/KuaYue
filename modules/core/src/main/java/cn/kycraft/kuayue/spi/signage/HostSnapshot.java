package cn.kycraft.kuayue.spi.signage;

import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Point-in-time snapshot of a {@link SignageHost}'s document and optimistic-concurrency revision.
 */
public record HostSnapshot(@Nullable SignageDocument document, long revision) {

    public Optional<SignageDocument> documentOptional() {
        return Optional.ofNullable(document);
    }
}
