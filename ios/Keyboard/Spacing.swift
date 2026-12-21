import Foundation

/// Whether a new word gets a space in front of it, read from the text before
/// the caret only (owner 261209, first tester round; Android `Spacing.kt`,
/// the same table letter for letter - change both together):
///
///  - none at the start of the field or of a line (`before` empty or ending
///    in whitespace) - a glide owed a space by the previous field no longer
///    puts one before the first word of a sentence;
///  - none right after an opening bracket or quote: `(new`, `„tak`, `¿qué`;
///  - a straight or curly quote that can both open and close (`" ' “ ‘`)
///    counts as opening only where an opening one stands - at the start,
///    after whitespace or after another opener. After a letter it closes
///    (`'yes'`), and the next word gets its space as before;
///  - everywhere else, a space.
enum Spacing {
    /// Only ever opening: brackets, low and angle quotes, Spanish marks.
    private static let openers = Set("([{„‚«‹¿¡")
    /// Opening or closing depending on what stands before them.
    private static let either = Set("\"'“‘")

    static func leadSpace(_ before: String) -> Bool {
        guard let last = before.last else { return false }
        if last.isWhitespace || openers.contains(last) { return false }
        if either.contains(last) {
            guard let prior = before.dropLast().last else { return false }
            return !(prior.isWhitespace || openers.contains(prior) || either.contains(prior))
        }
        return true
    }
}
