/**
 * Writes JDBC repositories at build time: for each repository port declared with {@link
 * io.joshuasalcedo.accounting.codegen.JdbcRepository}, the class that implements it and the table it keeps things in.
 */
module io.joshuasalcedo.accounting.codegen {
    requires java.compiler;
    exports io.joshuasalcedo.accounting.codegen;
    provides javax.annotation.processing.Processor with io.joshuasalcedo.accounting.codegen.JdbcRepositoryProcessor;
}
