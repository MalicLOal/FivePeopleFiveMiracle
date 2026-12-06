package secureview.action.validation;
import java.util.Set;
import secureview.action.validation.SuggestionValidator.Warning;
/** Compare complete successful scans of the same file with stable warning fingerprints. */
public final class AdoptionMetrics {
    public record Result(int resolved, int remaining, int unknown) {
        public Double resolutionRate() {
            return resolved + remaining == 0 ? null : 100.0 * resolved / (resolved + remaining);
        }
    }
    public static Result compare(Set<Warning> proposed, Set<Warning> next, boolean complete) {
        if (!complete || next == null) return new Result(0, 0, proposed.size());
        int remaining = (int) proposed.stream().filter(next::contains).count();
        return new Result(proposed.size()-remaining, remaining, 0);
    }
}
