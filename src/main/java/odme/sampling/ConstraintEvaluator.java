package odme.sampling;

import org.mariuszgromada.math.mxparser.Argument;
import org.mariuszgromada.math.mxparser.Expression;
import org.mariuszgromada.math.mxparser.License;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Evaluates ODME constraint expressions against a given sample of parameter values.
 *
 * <p>Supported forms include plain boolean expressions and nested
 * {@code if(condition) then (result) else fallback} expressions.</p>
 */
public class ConstraintEvaluator {

    static {
        License.iConfirmNonCommercialUse("ODME Project - Clausthal University");
    }

    private static final Pattern TOKEN_PATTERN = Pattern.compile("@([A-Za-z0-9_@\\-]+)");
    private static final Pattern NATIVE_CONDITIONAL = Pattern.compile("\\biff?\\s*\\(", Pattern.CASE_INSENSITIVE);
    private static final Pattern LANGUAGE_TOKEN_PATTERN = Pattern.compile(
            "@[A-Za-z0-9_@\\-]+|\\b(?:true|false)\\s*\\(\\s*\\)"
                    + "|\\b(?:true|false|and|or|not|div|mod)\\b",
            Pattern.CASE_INSENSITIVE);

    /** Check syntax before pruning resolves references to individual parameter bindings. */
    public void validateSyntax(String constraint) {
        Set<String> names = TOKEN_PATTERN.matcher(constraint).results()
                .map(match -> match.group(1)).collect(java.util.stream.Collectors.toSet());
        validate(constraint, names);
    }

    public void validate(String constraint, Set<String> variableNames) {
        validate(constraint, variableNames, constraint);
    }

    /** Checks a constraint whose variable references may have been resolved from model metadata. */
    public void validate(String constraint, Set<String> variableNames, String originalConstraint) {
        compile(constraint, originalConstraint, variableNames);
    }

    public boolean evaluate(String rawConstraint, Map<String, Double> sampleValues) {
        Expression expression;
        try {
            expression = prepareExpression(rawConstraint, rawConstraint, sampleValues).expression();
        } catch (IllegalArgumentException ex) {
            System.err.println(ex.getMessage());
            return false;
        }
        return expression.calculate() == 1.0;
    }

    private IllegalArgumentException invalidConstraint(String originalConstraint, String reason) {
        return new IllegalArgumentException("Invalid constraint:\n" + originalConstraint + "\n\n" + reason);
    }

    // Each slice owns its compiled expressions. Repair uses the same resolved references as evaluation.
    record Compiled(Expression expression, Map<String, Argument> arguments) {
        boolean matches(Map<String, Double> values) {
            arguments.forEach((name, argument) -> argument.setArgumentValue(values.get(name)));
            return expression.calculate() == 1.0;
        }
    }

    Compiled compile(String constraint, String original, Set<String> names) {
        Map<String, Double> placeholders = new LinkedHashMap<>();
        names.forEach(name -> placeholders.put(name, 0.0));
        Compiled compiled = prepareExpression(constraint, original, placeholders);
        if (!compiled.expression().checkSyntax()) {
            throw invalidConstraint(original, compiled.expression().getErrorMessage().strip());
        }
        return compiled;
    }

    private Compiled prepareExpression(String constraint, String originalConstraint,
                                         Map<String, Double> sampleValues) {
        String formattedConstraint = formatExpression(constraint);
        if (formattedConstraint == null) {
            throw invalidConstraint(originalConstraint, "Expected if(condition) then (result) else fallback.");
        }

        Matcher matcher = TOKEN_PATTERN.matcher(formattedConstraint);
        StringBuffer rewritten = new StringBuffer();
        Map<String, Argument> arguments = new LinkedHashMap<>();
        Map<String, String> aliasesByResolvedKey = new LinkedHashMap<>();
        int index = 0;

        while (matcher.find()) {
            String tokenBody = matcher.group(1);
            String resolvedKey = resolveSampleKey(tokenBody, sampleValues);
            if (resolvedKey == null) {
                throw invalidConstraint(originalConstraint, "Unknown or ambiguous variable '@" + tokenBody + "'.");
            }

            String alias = aliasesByResolvedKey.get(resolvedKey);
            if (alias == null) {
                alias = "v" + index++;
                aliasesByResolvedKey.put(resolvedKey, alias);
            }
            arguments.putIfAbsent(resolvedKey, new Argument(alias, sampleValues.get(resolvedKey)));
            matcher.appendReplacement(rewritten, Matcher.quoteReplacement(alias));
        }
        matcher.appendTail(rewritten);

        return new Compiled(new Expression(rewritten.toString(), arguments.values().toArray(Argument[]::new)), arguments);
    }

    private String resolveSampleKey(String tokenBody, Map<String, Double> sampleValues) {
        if (sampleValues.containsKey(tokenBody)) {
            return tokenBody;
        }

        String normalizedToken = normalize(tokenBody);

        List<String> normalizedMatches = sampleValues.keySet().stream()
                .filter(key -> normalize(key).equals(normalizedToken))
                .toList();
        if (normalizedMatches.size() == 1) {
            return normalizedMatches.get(0);
        }
        if (normalizedMatches.size() > 1) {
            return null;
        }

        List<String> suffixMatches = sampleValues.keySet().stream()
                .filter(key -> normalize(lastSegment(key)).equals(normalizedToken))
                .toList();
        if (suffixMatches.size() == 1) {
            return suffixMatches.get(0);
        }

        return null;
    }

    private String formatExpression(String rawExpression) {
        if (rawExpression == null || rawExpression.trim().isEmpty()) {
            return "1";
        }
        return convertConditionals(rawExpression.trim(), false);
    }

    private String convertConditionals(String expression, boolean usedInCondition) {
        String trimmed = unwrapOuterParentheses(expression.trim());
        if (!startsWithIfKeyword(trimmed)) {
            // Only the ODME then/else syntax may introduce a conditional.
            return NATIVE_CONDITIONAL.matcher(trimmed).find() ? null : normalizeLiteralBooleans(trimmed);
        }

        int conditionStart = trimmed.indexOf('(');
        if (conditionStart < 0) {
            return null;
        }

        int conditionEnd = findMatchingParenthesis(trimmed, conditionStart);
        if (conditionEnd < 0) {
            return null;
        }

        int thenIndex = indexOfKeywordOutsideParentheses(trimmed, "then", conditionEnd + 1);
        if (thenIndex < 0) {
            return null;
        }

        String condition = trimmed.substring(conditionStart + 1, conditionEnd).trim();
        String afterThen = trimmed.substring(thenIndex + 4).trim();
        int elseIndex = indexOfKeywordOutsideParentheses(afterThen, "else", 0);
        if (elseIndex < 0) {
            return null;
        }

        String thenPart = afterThen.substring(0, elseIndex).trim();
        String elsePart = afterThen.substring(elseIndex + 4).trim();

        String convertedCondition = convertConditionals(condition, true);
        String convertedThen = convertConditionals(unwrapOuterParentheses(thenPart), usedInCondition);
        String convertedElse = convertConditionals(unwrapOuterParentheses(elsePart), usedInCondition);
        if (convertedCondition == null || convertedThen == null || convertedElse == null) {
            return null;
        }

        String guard = "(" + convertedCondition + ")";
        String result = "((" + guard + " && (" + convertedThen + ")) || ((~" + guard + ") && (" + convertedElse + ")))";
        // With an undefined guard and two false branches, boolean algebra yields false.
        // Preserve NaN inside a condition so an enclosing else cannot turn it into acceptance.
        return usedInCondition ? "(0 * " + guard + " + " + result + ")" : result;
    }

    private boolean startsWithIfKeyword(String expression) {
        if (!expression.regionMatches(true, 0, "if", 0, 2)) {
            return false;
        }
        return expression.length() == 2 || Character.isWhitespace(expression.charAt(2)) || expression.charAt(2) == '(';
    }

    private int indexOfKeywordOutsideParentheses(String expression, String keyword, int startIndex) {
        int depth = 0;
        int nestedConditionals = 0;
        String lower = expression.toLowerCase(Locale.ROOT);
        String target = keyword.toLowerCase(Locale.ROOT);

        for (int i = Math.max(0, startIndex); i <= lower.length() - target.length(); i++) {
            char current = lower.charAt(i);
            if (current == '(') {
                depth++;
                continue;
            }
            if (current == ')') {
                depth = Math.max(0, depth - 1);
                continue;
            }
            if (depth == 0 && "else".equals(target) && lower.startsWith("if", i)
                    && keywordBoundary(lower, i, 2)) {
                nestedConditionals++;
            }
            if (depth == 0 && lower.startsWith(target, i) && keywordBoundary(lower, i, target.length())) {
                if ("else".equals(target) && nestedConditionals > 0) {
                    nestedConditionals--;
                    continue;
                }
                return i;
            }
        }
        return -1;
    }

    private boolean keywordBoundary(String expression, int index, int length) {
        boolean leftBoundary = index == 0 || Character.isWhitespace(expression.charAt(index - 1))
                || expression.charAt(index - 1) == ')';
        int rightIndex = index + length;
        return leftBoundary && (rightIndex >= expression.length()
                || Character.isWhitespace(expression.charAt(rightIndex))
                || expression.charAt(rightIndex) == '(');
    }

    private int findMatchingParenthesis(String expression, int openingIndex) {
        int depth = 0;
        for (int i = openingIndex; i < expression.length(); i++) {
            char current = expression.charAt(i);
            if (current == '(') {
                depth++;
            } else if (current == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private String unwrapOuterParentheses(String expression) {
        String trimmed = expression.trim();
        while (trimmed.startsWith("(") && trimmed.endsWith(")")) {
            int matching = findMatchingParenthesis(trimmed, 0);
            if (matching != trimmed.length() - 1) {
                break;
            }
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private String normalizeLiteralBooleans(String expression) {
        Matcher matcher = LANGUAGE_TOKEN_PATTERN.matcher(expression);
        StringBuffer normalized = new StringBuffer();
        while (matcher.find()) {
            String token = matcher.group();
            String replacement = token;
            if (!token.startsWith("@")) {
                String keyword = token.replaceAll("\\s|[()]", "").toLowerCase(Locale.ROOT);
                replacement = switch (keyword) {
                    case "true" -> "1";
                    case "false" -> "0";
                    case "and" -> "&&";
                    case "or" -> "||";
                    case "div" -> "/";
                    case "mod" -> "#";
                    default -> keyword;
                };
            }
            matcher.appendReplacement(normalized, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(normalized);
        return normalized.toString();
    }

    private String normalize(String value) {
        return value.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private String lastSegment(String key) {
        String[] segments = key.split("[_@]");
        return segments.length == 0 ? key : segments[segments.length - 1];
    }
}
