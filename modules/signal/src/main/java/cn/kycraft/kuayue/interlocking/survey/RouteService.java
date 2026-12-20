package cn.kycraft.kuayue.interlocking.survey;

import java.util.Objects;
import java.util.UUID;

/** One line's direction and local passage number, independently of physical section. */
public record RouteService(UUID line, boolean up, int pass) {
    public RouteService {
        Objects.requireNonNull(line);
    }
}
