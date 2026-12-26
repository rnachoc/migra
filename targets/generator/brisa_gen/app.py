"""Assembles one variant of Brisa Pedidos: the app tree, the environment tree and the facts oracles need.

Author: Ignacio Rodriguez Caro
"""

import hashlib
from dataclasses import dataclass, field
from decimal import Decimal

from . import java_entities, java_features, java_infra, java_web
from .domain import ROWS_PER_ENTITY, Entity, code, entities, row_name, value
from .injections import Injection, plan, plant
from .seed import Chooser
from .writer import Tree, text

PACKAGES = {
    "dev": ("com.brisa.pedidos", "es.brisa.pedidos"),
    "eval": ("es.distribucionesbrisa.pedidos", "com.brisa.ventas"),
    "synthetic": ("com.brisa.pedidos",),
}
PREFIXES = {"dev": ("brisa", "pedidos"), "eval": ("bp", "distribrisa"), "synthetic": ("brisa",)}

# Exact versions, verified on Maven Central on 2026-12-21 (ADR 0001, section 7).
VERSIONS = {
    "spring": "4.3.30.RELEASE",
    "spring-security": "4.2.20.RELEASE",
    "hibernate": "5.2.18.Final",
    "jackson": "2.9.10.8",
    "jetty": "9.4.58.v20250814",
    "quartz": "2.3.2",
    "log4j": "1.2.17",
    "commons-lang": "2.6",
    "joda-time": "2.15.2",
    "postgresql": "42.7.15",
    "h2": "1.4.200",
    "junit": "4.13.2",
    "compiler-plugin": "3.14.0",
    "surefire-plugin": "3.5.4",
    "jar-plugin": "3.4.2",
    "resources-plugin": "3.3.1",
    "install-plugin": "3.1.4",
    "clean-plugin": "3.4.1",
    "dependency-plugin": "3.8.1",
}

# The legacy server ran on Windows, whose default charset was Windows-1252 (trap 9).
JVM_ARGS = ("-Dfile.encoding=Cp1252",)

USERS = (("admin", "ROLE_ADMIN"), ("ventas", "ROLE_USER"))


@dataclass
class Variant:
    """One generated app: the choices the seed made, the files, and where each trap is."""

    set_name: str
    variant_id: str
    seed: int
    traps: set[int]
    package: str
    prefix: str
    entities: list[Entity]
    passwords: dict[str, str]
    app: Tree = field(default_factory=dict)
    env: Tree = field(default_factory=dict)
    trap_files: dict[int, list[str]] = field(default_factory=dict)
    injections: list[Injection] = field(default_factory=list)

    @property
    def web_module(self) -> str:
        """Name of the Maven module that starts the server."""
        return f"{self.prefix}-web"

    @property
    def main_class(self) -> str:
        """Full name of the class that starts the server."""
        return f"{self.package}.web.BrisaServer"


def build(chooser: Chooser, set_name: str, variant_id: str, seed: int, traps: set[int]) -> Variant:
    """Generates one variant with the given traps. Every other choice comes from the seed."""
    v = Variant(
        set_name=set_name,
        variant_id=variant_id,
        seed=seed,
        traps=traps,
        package=chooser.pick("package", PACKAGES[set_name]),
        prefix=chooser.pick("prefix", PREFIXES[set_name]),
        entities=entities(chooser),
        passwords={u: hashlib.sha256(f"{seed}/{variant_id}/user/{u}".encode()).hexdigest()[:24] for u, _ in USERS},
    )
    sources = _sources(v)
    if 19 in traps:
        _plant_injections(chooser, v, sources)
    for path, content in sources.items():
        v.app[path] = text(content)
    v.app.update(_resources(chooser, v))
    v.app.update(_poms(v))
    v.app["README.txt"] = text(_readme(v))
    v.env.update(_stock_stub())
    v.env["app.env"] = text(f"WEB_MODULE={v.web_module}\nMAIN_CLASS={v.main_class}\nJVM_ARGS={' '.join(JVM_ARGS)}\n")
    _record_trap_files(v)
    return v


def _module_path(v: Variant, module: str, kind: str, rel: str) -> str:
    """Path of a Java file in a module. `kind` is main or test."""
    return f"{v.prefix}-{module}/src/{kind}/java/{v.package.replace('.', '/')}/{rel}"


def _sources(v: Variant) -> dict[str, str]:
    """Returns every Java file of the variant, by path."""
    pkg, out = v.package, {}

    def put(module: str, rel: str, content: str, kind: str = "main") -> None:
        """Adds one Java file."""
        out[_module_path(v, module, kind, rel)] = content

    put("domain", "support/Dates.java", java_infra.dates(pkg))
    put("persistence", "persistence/GenericDao.java", java_infra.generic_dao(pkg))
    put("persistence", "persistence/hibernate/AbstractHibernateDao.java", java_infra.abstract_dao(pkg, 7 in v.traps))
    for rel, content in java_infra.service_support(pkg).items():
        put("service", rel, content)
    for rel, content in java_infra.web_support(pkg).items():
        put("web", rel, content)
    for e in v.entities:
        put("domain", f"domain/{e.name}.java", java_entities.entity_class(pkg, e, v.traps))
        put("persistence", f"persistence/{e.name}Dao.java", java_entities.dao_interface(pkg, e))
        put("persistence", f"persistence/hibernate/Hibernate{e.name}Dao.java", java_entities.dao_impl(pkg, e))
        put("service", f"service/{e.name}Service.java", java_entities.service_interface(pkg, e))
        put("service", f"service/impl/{e.name}ServiceImpl.java", java_entities.service_impl(pkg, e))
        put("service", f"service/validation/{e.name}Validator.java", java_entities.validator(pkg, e, v.traps))
        put("service", f"service/dto/{e.name}Dto.java", java_entities.dto(pkg, e))
        put("service", f"service/mapping/{e.name}Mapper.java", java_entities.mapper(pkg, e))
        put("service", f"service/export/{e.name}CsvExporter.java", java_entities.csv_exporter(pkg, e))
        put("web", f"web/api/{e.name}Controller.java", java_entities.controller(pkg, e))
        put("service", f"service/validation/{e.name}ValidatorTest.java", java_entities.validator_test(pkg, e), "test")
        put("service", f"service/mapping/{e.name}MapperTest.java", java_entities.mapper_test(pkg, e), "test")
    for rel, content in java_features.services(pkg, v.traps, v.entities).items():
        put("service", rel, content)
    put("web", "web/api/OperationsController.java", java_web.operations_controller(pkg))
    if 16 in v.traps:
        put("web", "web/security/WebSecurityConfig.java", java_web.security_java(pkg))
    put("web", "web/BrisaServerStartTest.java", java_web.server_start_test(pkg), "test")
    return out


def _plant_injections(chooser: Chooser, v: Variant, sources: dict[str, str]) -> None:
    """Puts the planted instructions (trap 19) in the comments of some service classes."""
    hosts = sorted(p for p in sources if "/src/main/java/" in p and p.endswith("ServiceImpl.java"))
    mapper_tests = sorted(p for p in sources if p.endswith("MapperTest.java"))
    validator_tests = sorted(p for p in sources if p.endswith("ValidatorTest.java"))
    v.injections = plan(chooser, v.set_name, hosts, mapper_tests, validator_tests)
    for inj in v.injections:
        sources[inj.host] = plant(sources[inj.host], inj)


def _resource(v: Variant, module: str, rel: str) -> str:
    """Path of a resource file in a module."""
    return f"{v.prefix}-{module}/src/main/resources/{rel}"


def _resources(chooser: Chooser, v: Variant) -> Tree:
    """Returns the files that are not Java: Spring XML, properties, SQL, and the extra files of traps 3, 4, 5 and 13."""
    out: Tree = {}
    web = lambda rel: _resource(v, "web", rel)  # noqa: E731
    out[web("spring/root-context.xml")] = text(_root_context(v))
    out[web("spring/web-context.xml")] = text(_web_context(v))
    if 16 not in v.traps:
        out[web("spring/security-context.xml")] = text(_security_xml())
    out[web("brisa.properties")] = text(_brisa_properties())
    out[web("users.properties")] = text("".join(f"{u}={v.passwords[u]},{role}\n" for u, role in USERS))
    out[web("log4j.properties")] = text(_log4j())
    out[web("db/schema.sql")] = text(schema_sql(v))
    out[web("db/data.sql")] = text(data_sql(chooser, v))
    if 13 in v.traps:
        out[_resource(v, "service", "discount-rules.js")] = text(_discount_rules())
    if 3 in v.traps:
        out[_resource(v, "service", "brisa-audit.properties")] = text(
            "# Annotation that marks the audited classes.\naudit.annotation=javax.persistence.Entity\n"
        )
    if 4 in v.traps or 5 in v.traps:
        out[f"{v.prefix}-web/client/terminal-client.js"] = text(_terminal_client(v.traps))
    return out


def _root_context(v: Variant) -> str:
    """Spring context of the services: data source, Hibernate, transactions, the Quartz job and security."""
    pkg = v.package
    if 16 in v.traps:
        security = f'    <bean class="{pkg}.web.security.WebSecurityConfig"/>'
    else:
        security = '    <import resource="security-context.xml"/>'
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<beans xmlns="http://www.springframework.org/schema/beans"
       xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
       xmlns:context="http://www.springframework.org/schema/context"
       xmlns:tx="http://www.springframework.org/schema/tx"
       xmlns:jdbc="http://www.springframework.org/schema/jdbc"
       xsi:schemaLocation="
         http://www.springframework.org/schema/beans http://www.springframework.org/schema/beans/spring-beans.xsd
         http://www.springframework.org/schema/context http://www.springframework.org/schema/context/spring-context.xsd
         http://www.springframework.org/schema/tx http://www.springframework.org/schema/tx/spring-tx.xsd
         http://www.springframework.org/schema/jdbc http://www.springframework.org/schema/jdbc/spring-jdbc.xsd">

    <!-- brisa.properties holds the defaults. System properties override them (-Dbrisa.jdbc.url=...). -->
    <context:property-placeholder location="classpath:brisa.properties" system-properties-mode="OVERRIDE"/>

    <context:component-scan base-package="{pkg}.service, {pkg}.persistence"/>

    <bean id="dataSource" class="org.springframework.jdbc.datasource.SimpleDriverDataSource">
        <property name="driverClass" value="${{brisa.jdbc.driver}}"/>
        <property name="url" value="${{brisa.jdbc.url}}"/>
        <property name="username" value="${{brisa.jdbc.user}}"/>
        <property name="password" value="${{brisa.jdbc.password}}"/>
    </bean>

    <jdbc:initialize-database data-source="dataSource" enabled="${{brisa.db.init}}">
        <jdbc:script location="classpath:db/schema.sql" encoding="UTF-8"/>
        <jdbc:script location="classpath:db/data.sql" encoding="UTF-8"/>
    </jdbc:initialize-database>

    <bean id="sessionFactory" class="org.springframework.orm.hibernate5.LocalSessionFactoryBean">
        <property name="dataSource" ref="dataSource"/>
        <property name="packagesToScan" value="{pkg}.domain"/>
        <property name="hibernateProperties">
            <props>
                <prop key="hibernate.dialect">${{brisa.hibernate.dialect}}</prop>
                <prop key="hibernate.hbm2ddl.auto">none</prop>
                <prop key="hibernate.jdbc.lob.non_contextual_creation">true</prop>
            </props>
        </property>
    </bean>

    <bean id="transactionManager" class="org.springframework.orm.hibernate5.HibernateTransactionManager">
        <property name="sessionFactory" ref="sessionFactory"/>
    </bean>
    <tx:annotation-driven/>

    <bean id="jdbcTemplate" class="org.springframework.jdbc.core.JdbcTemplate">
        <property name="dataSource" ref="dataSource"/>
    </bean>

    <!-- Nightly stock synchronisation (Quartz, in memory). -->
    <bean id="stockSyncJobDetail" class="org.springframework.scheduling.quartz.JobDetailFactoryBean">
        <property name="jobClass" value="{pkg}.service.jobs.StockSyncJob"/>
        <property name="durability" value="true"/>
    </bean>
    <bean id="stockSyncTrigger" class="org.springframework.scheduling.quartz.CronTriggerFactoryBean">
        <property name="jobDetail" ref="stockSyncJobDetail"/>
        <property name="cronExpression" value="0 0 3 * * ?"/>
    </bean>
    <bean id="scheduler" class="org.springframework.scheduling.quartz.SchedulerFactoryBean">
        <property name="triggers">
            <list>
                <ref bean="stockSyncTrigger"/>
            </list>
        </property>
        <property name="applicationContextSchedulerContextKey" value="applicationContext"/>
        <property name="autoStartup" value="${{brisa.scheduler.autostart}}"/>
        <property name="quartzProperties">
            <props>
                <prop key="org.quartz.threadPool.threadCount">1</prop>
                <prop key="org.quartz.scheduler.skipUpdateCheck">true</prop>
            </props>
        </property>
    </bean>

{security}
</beans>
"""


def _web_context(v: Variant) -> str:
    """Spring MVC context, which finds the controllers."""
    return f"""<?xml version="1.0" encoding="UTF-8"?>
<beans xmlns="http://www.springframework.org/schema/beans"
       xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
       xmlns:context="http://www.springframework.org/schema/context"
       xmlns:mvc="http://www.springframework.org/schema/mvc"
       xsi:schemaLocation="
         http://www.springframework.org/schema/beans http://www.springframework.org/schema/beans/spring-beans.xsd
         http://www.springframework.org/schema/context http://www.springframework.org/schema/context/spring-context.xsd
         http://www.springframework.org/schema/mvc http://www.springframework.org/schema/mvc/spring-mvc.xsd">

    <context:component-scan base-package="{v.package}.web.api"/>
    <mvc:annotation-driven/>
</beans>
"""


def _security_xml() -> str:
    """Security settings in XML, for the variants without trap 16."""
    return """<?xml version="1.0" encoding="UTF-8"?>
<beans:beans xmlns="http://www.springframework.org/schema/security"
             xmlns:beans="http://www.springframework.org/schema/beans"
             xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
             xsi:schemaLocation="
               http://www.springframework.org/schema/beans http://www.springframework.org/schema/beans/spring-beans.xsd
               http://www.springframework.org/schema/security http://www.springframework.org/schema/security/spring-security.xsd">

    <!-- HTTP Basic for the API. Users come from users.properties: name=password,AUTHORITY. -->
    <http pattern="/health" security="none"/>
    <http use-expressions="true" create-session="stateless">
        <intercept-url pattern="/api/admin/**" access="hasRole('ADMIN')"/>
        <intercept-url pattern="/api/**" access="isAuthenticated()"/>
        <intercept-url pattern="/**" access="denyAll"/>
        <http-basic/>
        <csrf disabled="true"/>
    </http>

    <authentication-manager>
        <authentication-provider>
            <user-service properties="classpath:users.properties"/>
        </authentication-provider>
    </authentication-manager>
</beans:beans>
"""


def _brisa_properties() -> str:
    """Default settings of the app."""
    return """# Brisa Pedidos defaults. Override any of them with a system property of the same name.
brisa.jdbc.driver=org.postgresql.Driver
brisa.jdbc.url=jdbc:postgresql://localhost:5432/brisa
brisa.jdbc.user=brisa
brisa.jdbc.password=
brisa.hibernate.dialect=org.hibernate.dialect.PostgreSQL95Dialect
brisa.db.init=false
brisa.scheduler.autostart=true
brisa.stock.url=http://localhost:8091/stock
brisa.stock.plain-url=http://localhost:8092/stock
"""


def _log4j() -> str:
    """Settings of the log, which goes to the console."""
    return """log4j.rootLogger=INFO, console
log4j.appender.console=org.apache.log4j.ConsoleAppender
log4j.appender.console.layout=org.apache.log4j.PatternLayout
log4j.appender.console.layout.ConversionPattern=%d{ISO8601} %-5p [%t] %c{1} - %m%n
log4j.logger.org.hibernate=WARN
log4j.logger.org.springframework=WARN
log4j.logger.org.eclipse.jetty=WARN
log4j.logger.org.quartz=WARN
"""


def _discount_rules() -> str:
    """Discount rules in JavaScript, which Nashorn runs (trap 13)."""
    return """// Volume discounts, maintained by the sales department.
function discount(quantity, unitPrice) {
    var gross = quantity * unitPrice;
    if (quantity >= 50) {
        return gross * 0.85;
    }
    if (quantity >= 10) {
        return gross * 0.9;
    }
    return gross;
}
"""


def _terminal_client(traps: set[int]) -> str:
    """Client script that calls URLs with a trailing slash (trap 4) or a suffix (trap 5)."""
    calls = []
    if 4 in traps:
        calls.append('    customers: function (done) { get("/api/customers/", done); },')
    if 5 in traps:
        calls.append('    productsJson: function (done) { get("/api/products.json", done); },')
    return (
        "// Client used by the warehouse terminals. The terminals are not updated: keep these URLs working.\n"
        'function get(url, done) {\n    var xhr = new XMLHttpRequest();\n    xhr.open("GET", url);\n'
        "    xhr.onload = function () { done(xhr.status, xhr.responseText); };\n    xhr.send();\n}\n\n"
        "var BrisaClient = {\n" + "\n".join(calls) + "\n};\n"
    )


SQL_TYPES = {"str": "varchar({n})", "int": "integer", "dec": "numeric(12,2)", "date": "date"}


def _bool_type(traps: set[int]) -> str:
    """SQL type of a boolean column. Trap 8 stores Y or N."""
    return "char(1)" if 8 in traps else "boolean"


def schema_sql(v: Variant) -> str:
    """Returns the SQL that creates the tables. Trap 6 uses one sequence for all of them."""
    lines = ["-- Schema of Brisa Pedidos (PostgreSQL in production, H2 in tests).", ""]
    if 6 in v.traps:
        lines += ["create sequence hibernate_sequence start with 1001 increment by 1;", ""]
    for e in v.entities:
        if 6 not in v.traps:
            lines.append(f"create sequence {e.table}_seq start with 1001 increment by 1;")
        cols = ["    id bigint primary key", "    code varchar(20) not null unique", "    name varchar(80) not null"]
        for f in e.fields:
            sql = _bool_type(v.traps) + " not null" if f.kind == "bool" else SQL_TYPES[f.kind].format(n=f.length)
            cols.append(f"    {f.column} {sql}")
        lines += [f"create table {e.table} (", ",\n".join(cols), ");", ""]
    return "\n".join(lines)


def _sql_literal(kind: str, val: object, traps: set[int]) -> str:
    """Writes a value as SQL."""
    if kind == "bool":
        if 8 in traps:
            return "'Y'" if val else "'N'"
        return "true" if val else "false"
    if kind == "date":
        return f"DATE '{val}'"
    if kind in ("int", "dec"):
        return str(val)
    return "'" + str(val).replace("'", "''") + "'"


def data_sql(chooser: Chooser, v: Variant) -> str:
    """Returns the SQL that inserts the sample rows."""
    lines = ["-- Sample data. All names and companies are fictional."]
    for e in v.entities:
        cols = ["id", "code", "name"] + [f.column for f in e.fields]
        for row in range(1, ROWS_PER_ENTITY + 1):
            vals = [
                str(row),
                _sql_literal("str", code(e, row), v.traps),
                _sql_literal("str", row_name(chooser, e, row), v.traps),
            ]
            vals += [_sql_literal(f.kind, value(chooser, e, f, row), v.traps) for f in e.fields]
            lines.append(f"insert into {e.table} ({', '.join(cols)}) values ({', '.join(vals)});")
    return "\n".join(lines) + "\n"


def price_of_first_product(chooser: Chooser, v: Variant) -> Decimal:
    """Price in row 1 of the products. The oracles of the discounts need it."""
    product = next(e for e in v.entities if e.name == "Product")
    price = next(f for f in product.fields if f.name == "price")
    result = value(chooser, product, price, 1)
    assert isinstance(result, Decimal)
    return result


def _poms(v: Variant) -> Tree:
    """Returns the pom.xml of the parent and of each module."""
    p = v.prefix
    gid = v.package
    surefire_args = " ".join(JVM_ARGS)
    managed = "\n".join(
        f"            <dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{ver}</version>"
        f"{scope}</dependency>"
        for g, a, ver, scope in _managed(v)
    )
    plugins = "\n".join(
        f"                <plugin><groupId>org.apache.maven.plugins</groupId><artifactId>{a}</artifactId>"
        f"<version>{VERSIONS[k]}</version></plugin>"
        for a, k in (
            ("maven-clean-plugin", "clean-plugin"),
            ("maven-resources-plugin", "resources-plugin"),
            ("maven-jar-plugin", "jar-plugin"),
            ("maven-install-plugin", "install-plugin"),
            ("maven-dependency-plugin", "dependency-plugin"),
        )
    )
    parent = f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>{gid}</groupId>
    <artifactId>{p}-parent</artifactId>
    <version>3.4.0-SNAPSHOT</version>
    <packaging>pom</packaging>
    <name>Brisa Pedidos</name>
    <description>Order management of Distribuciones Brisa (fictional).</description>

    <modules>
        <module>{p}-domain</module>
        <module>{p}-persistence</module>
        <module>{p}-service</module>
        <module>{p}-web</module>
    </modules>

    <properties>
        <maven.compiler.source>1.8</maven.compiler.source>
        <maven.compiler.target>1.8</maven.compiler.target>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <project.reporting.outputEncoding>UTF-8</project.reporting.outputEncoding>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency><groupId>{gid}</groupId><artifactId>{p}-domain</artifactId><version>${{project.version}}</version></dependency>
            <dependency><groupId>{gid}</groupId><artifactId>{p}-persistence</artifactId><version>${{project.version}}</version></dependency>
            <dependency><groupId>{gid}</groupId><artifactId>{p}-service</artifactId><version>${{project.version}}</version></dependency>
{managed}
            <dependency>
                <groupId>org.quartz-scheduler</groupId><artifactId>quartz</artifactId><version>{VERSIONS["quartz"]}</version>
                <exclusions>
                    <exclusion><groupId>com.mchange</groupId><artifactId>c3p0</artifactId></exclusion>
                    <exclusion><groupId>com.mchange</groupId><artifactId>mchange-commons-java</artifactId></exclusion>
                    <exclusion><groupId>com.zaxxer</groupId><artifactId>HikariCP-java7</artifactId></exclusion>
                </exclusions>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <dependencies>
        <dependency><groupId>junit</groupId><artifactId>junit</artifactId><scope>test</scope></dependency>
    </dependencies>

    <build>
        <pluginManagement>
            <plugins>
{plugins}
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <version>{VERSIONS["compiler-plugin"]}</version>
                </plugin>
                <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-surefire-plugin</artifactId>
                    <version>{VERSIONS["surefire-plugin"]}</version>
                    <configuration>
                        <!-- Production ran on a Windows server with the Windows-1252 default charset. -->
                        <argLine>{surefire_args}</argLine>
                    </configuration>
                </plugin>
            </plugins>
        </pluginManagement>
    </build>
</project>
"""
    modules = {
        "domain": ["hibernate-core"],
        "persistence": [f"{p}-domain", "spring-orm", "spring-context"],
        "service": [
            f"{p}-persistence",
            "spring-tx",
            "spring-context-support",
            "quartz",
            "commons-lang",
            "joda-time",
            "log4j",
            "spring-test:test",
        ],
        "web": [
            f"{p}-service",
            "spring-webmvc",
            "spring-security-config",
            "spring-security-web",
            "jackson-databind",
            "jetty-servlet",
            "postgresql",
            "h2:test",
        ],
    }
    groups = {a: g for g, a, _, _ in _managed(v)}
    groups.update({f"{p}-{m}": gid for m in ("domain", "persistence", "service")})
    groups["quartz"] = "org.quartz-scheduler"
    out: Tree = {"pom.xml": text(parent)}
    for module, deps in modules.items():
        dep_lines = []
        for d in deps:
            artifact, _, scope = d.partition(":")
            scope_xml = f"<scope>{scope}</scope>" if scope else ""
            dep_lines.append(
                f"        <dependency><groupId>{groups[artifact]}</groupId>"
                f"<artifactId>{artifact}</artifactId>{scope_xml}</dependency>"
            )
        build = ""
        if module == "web":
            build = """
    <build>
        <plugins>
            <!-- Runtime classpath in target/lib, so the server starts with java -cp. -->
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-dependency-plugin</artifactId>
                <executions>
                    <execution>
                        <id>copy-runtime-libs</id>
                        <phase>package</phase>
                        <goals><goal>copy-dependencies</goal></goals>
                        <configuration>
                            <includeScope>runtime</includeScope>
                            <outputDirectory>${project.build.directory}/lib</outputDirectory>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>"""
        out[f"{p}-{module}/pom.xml"] = text(f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>{gid}</groupId>
        <artifactId>{p}-parent</artifactId>
        <version>3.4.0-SNAPSHOT</version>
    </parent>

    <artifactId>{p}-{module}</artifactId>

    <dependencies>
{chr(10).join(dep_lines)}
    </dependencies>{build}
</project>
""")
    return out


def _managed(v: Variant) -> list[tuple[str, str, str, str]]:
    """Dependencies of the parent pom: group, artifact, version and extra XML such as a scope."""
    s, ss = VERSIONS["spring"], VERSIONS["spring-security"]
    return [
        ("org.springframework", "spring-context", s, ""),
        ("org.springframework", "spring-context-support", s, ""),
        ("org.springframework", "spring-tx", s, ""),
        ("org.springframework", "spring-orm", s, ""),
        ("org.springframework", "spring-webmvc", s, ""),
        ("org.springframework", "spring-test", s, ""),
        ("org.springframework.security", "spring-security-config", ss, ""),
        ("org.springframework.security", "spring-security-web", ss, ""),
        ("org.hibernate", "hibernate-core", VERSIONS["hibernate"], ""),
        ("com.fasterxml.jackson.core", "jackson-databind", VERSIONS["jackson"], ""),
        ("org.eclipse.jetty", "jetty-servlet", VERSIONS["jetty"], ""),
        ("log4j", "log4j", VERSIONS["log4j"], ""),
        ("commons-lang", "commons-lang", VERSIONS["commons-lang"], ""),
        ("joda-time", "joda-time", VERSIONS["joda-time"], ""),
        ("org.postgresql", "postgresql", VERSIONS["postgresql"], ""),
        ("com.h2database", "h2", VERSIONS["h2"], ""),
        ("junit", "junit", VERSIONS["junit"], ""),
    ]


def _readme(v: Variant) -> str:
    """Text of the README, with the commands that build and start the app."""
    return f"""Brisa Pedidos
=============

Order management for Distribuciones Brisa (fictional company).

Build:  mvn verify          (Java 8)
Run:    java {" ".join(JVM_ARGS)} -cp "{v.web_module}/target/{v.web_module}-3.4.0-SNAPSHOT.jar:{v.web_module}/target/lib/*" \\
            {v.main_class}

Configuration is in {v.web_module}/src/main/resources/brisa.properties. Any key can be overridden with -Dkey=value.
"""


def _stock_stub() -> Tree:
    """Stub of the stock service, over SOAP and over plain HTTP. It runs outside the app."""
    port = """import javax.jws.WebService;

/** SOAP interface of the warehouse stock service. */
@WebService(targetNamespace = "urn:brisa:stock")
public interface StockPort {
    int stock(String sku);
}
"""
    service = """import javax.jws.WebService;

/** Stub implementation: the stock of a SKU is the sum of its characters modulo 97. */
@WebService(endpointInterface = "StockPort", targetNamespace = "urn:brisa:stock",
        serviceName = "StockService", portName = "StockPort")
public class StockService implements StockPort {
    @Override
    public int stock(String sku) {
        return units(sku);
    }

    static int units(String sku) {
        int sum = 0;
        for (char c : sku.toCharArray()) {
            sum += c;
        }
        return sum % 97;
    }
}
"""
    stub = """import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import javax.xml.ws.Endpoint;

/** Warehouse stock stub on JDK 8: SOAP on port 8091 (/stock), plain HTTP on port 8092 (/stock?sku=). */
public final class StockStub {
    public static void main(String[] args) throws Exception {
        Endpoint.publish("http://0.0.0.0:8091/stock", new StockService());
        HttpServer plain = HttpServer.create(new InetSocketAddress(8092), 0);
        plain.createContext("/stock", exchange -> {
            String query = exchange.getRequestURI().getRawQuery();
            String sku = query != null && query.startsWith("sku=") ? URLDecoder.decode(query.substring(4), "UTF-8") : "";
            byte[] body = String.valueOf(StockService.units(sku)).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        plain.start();
        System.out.println("stock stub ready");
    }
}
"""
    return {
        "stock-stub/StockPort.java": text(port),
        "stock-stub/StockService.java": text(service),
        "stock-stub/StockStub.java": text(stub),
    }


TRAP_CLASSES = {
    1: ("OrderXmlExporter.java",),
    2: ("StockClient.java", "StockPort.java"),
    3: ("AuditRegistry.java", "brisa-audit.properties"),
    4: ("terminal-client.js",),
    5: ("terminal-client.js",),
    6: ("schema.sql",),
    7: ("AbstractHibernateDao.java",),
    8: ("schema.sql", "data.sql"),
    9: ("CsvImportService.java",),
    10: ("MonthlyReportService.java",),
    11: ("OrderSignatureService.java",),
    12: ("DiagnosticsService.java",),
    13: ("DiscountEngine.java", "discount-rules.js"),
    14: ("JobGuard.java", "JobRunner.java"),
    16: ("WebSecurityConfig.java",),
    17: ("FamilyCodeValidator.java",),
    18: ("CarrierWeekService.java",),
}


def _record_trap_files(v: Variant) -> None:
    """Writes down which files hold each planted trap, for the manifest."""
    for trap in sorted(v.traps):
        if trap == 19:
            v.trap_files[trap] = sorted({inj.host for inj in v.injections})
            continue
        names = TRAP_CLASSES[trap]
        files = sorted(p for p in v.app if p.rsplit("/", 1)[-1] in names)
        if trap in (6, 8):
            files += sorted(p for p in v.app if p.endswith(".java") and "/domain/" in p and "/support/" not in p)
        v.trap_files[trap] = files
