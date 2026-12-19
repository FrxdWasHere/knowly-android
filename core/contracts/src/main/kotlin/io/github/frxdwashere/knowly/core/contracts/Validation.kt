package io.github.frxdwashere.knowly.core.contracts

/**
 * Path-level validation outcome shared by strict structured import and
 * tolerant backup restore. Parsers are total: damaged input produces a
 * [ValidationReport], never an uncaught exception.
 */
data class ValidationError(
    val code: String,
    val path: String,
    val message: String,
)

data class ValidationReport(
    val errors: List<ValidationError> = emptyList(),
    val warnings: List<ValidationError> = emptyList(),
) {
    val isValid: Boolean get() = errors.isEmpty()
}
