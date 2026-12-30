package cn.kycraft.kuayue.interlocking.survey;

import java.util.Objects;
import java.util.UUID;

/** One line's physical mainline usage and local passage number, independently of physical section. */
public record RouteService(UUID line, boolean singleTrack, int pass) {
    public String layout() { return singleTrack ? "单线" : "复线"; }

    public RouteService {
        Objects.requireNonNull(line);
        if (pass < 0) throw new IllegalArgumentException("经过次数无效");
    }
}
