package kr.gcare.persistence.dialect;

import java.sql.Types;
import org.hibernate.dialect.PostgreSQL95Dialect;
import org.hibernate.type.descriptor.sql.BinaryTypeDescriptor;
import org.hibernate.type.descriptor.sql.LongVarcharTypeDescriptor;
import org.hibernate.type.descriptor.sql.SqlTypeDescriptor;

/**
 * PostgreSQL-specific mapping of JPA {@code @Lob} fields (ICARE-54).
 *
 * <p>Entities use the portable {@code @Lob byte[]} / {@code @Lob String} mapping. Hibernate 5.2 maps
 * these to {@code oid} (large objects) on PostgreSQL, which leaves orphaned large objects after
 * deletes and needs transaction-bound access. This dialect stores them as {@code bytea} and
 * {@code text} instead and reads and writes them as plain values.
 *
 * <p>Dependency: this class is only used when {@code gcare.jpa.dialect} names it. Alternative for
 * another database: use that database's stock Hibernate dialect, which needs no change in the
 * entities. Alternative for PostgreSQL without this class: drop {@code @Lob} and size the columns,
 * which was rejected because H2 pads {@code binary(n)} columns to n bytes in the test suite and
 * other databases limit non-LOB binary columns.
 */
public class GcarePostgreSQLDialect extends PostgreSQL95Dialect {
    public GcarePostgreSQLDialect() {
        super();
        registerColumnType(Types.BLOB, "bytea");
        registerColumnType(Types.CLOB, "text");
    }

    @Override
    public SqlTypeDescriptor remapSqlTypeDescriptor(SqlTypeDescriptor descriptor) {
        switch (descriptor.getSqlType()) {
            case Types.BLOB:
                return BinaryTypeDescriptor.INSTANCE;
            case Types.CLOB:
                return LongVarcharTypeDescriptor.INSTANCE;
            default:
                return super.remapSqlTypeDescriptor(descriptor);
        }
    }
}
