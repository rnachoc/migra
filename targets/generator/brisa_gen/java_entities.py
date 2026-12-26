"""Per-entity Java sources: entity, DAO, service, validator, DTO, mapper, controller and thin tests.

Author: Ignacio Rodriguez Caro
"""

from .domain import Entity, Field

JAVA_TYPES = {"str": "String", "int": "Integer", "dec": "BigDecimal", "date": "Date", "bool": "boolean"}
DTO_TYPES = {"str": "String", "int": "Integer", "dec": "BigDecimal", "date": "String", "bool": "boolean"}


def cap(name: str) -> str:
    """Makes the first letter upper case."""
    return name[0].upper() + name[1:]


def all_fields(entity: Entity) -> list[Field]:
    """Fields of an entity with code and name, which every entity has."""
    return [Field("code", "str", 20), Field("name", "str", 80), *entity.fields]


def getter(field: Field) -> str:
    """Name of the Java getter of a field."""
    return ("is" if field.kind == "bool" else "get") + cap(field.name)


def entity_class(pkg: str, e: Entity, traps: set[int]) -> str:
    """JPA entity. Trap 6 changes how ids are made, and trap 8 how booleans are stored."""
    lines = [
        f"package {pkg}.domain;",
        "",
        "import java.io.Serializable;",
        "import java.math.BigDecimal;",
        "import java.util.Date;",
        "import javax.persistence.Column;",
        "import javax.persistence.Entity;",
        "import javax.persistence.GeneratedValue;",
        "import javax.persistence.GenerationType;",
        "import javax.persistence.Id;",
    ]
    if 6 not in traps:
        lines.append("import javax.persistence.SequenceGenerator;")
    lines += [
        "import javax.persistence.Table;",
        "import javax.persistence.Temporal;",
        "import javax.persistence.TemporalType;",
    ]
    if 8 in traps:
        lines.append("import org.hibernate.annotations.Type;")
    lines += [
        "",
        "/**",
        f" * {e.name} as stored in table {e.table}.",
        " */",
        "@Entity",
        f'@Table(name = "{e.table}")',
        f"public class {e.name} implements Serializable {{",
        "",
        "    private static final long serialVersionUID = 1L;",
        "",
        "    @Id",
    ]
    if 6 in traps:
        lines.append("    @GeneratedValue(strategy = GenerationType.AUTO)")
    else:
        lines += [
            f'    @SequenceGenerator(name = "{e.table}_gen", sequenceName = "{e.table}_seq", allocationSize = 1)',
            f'    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "{e.table}_gen")',
        ]
    lines += ["    private Long id;", ""]
    for f in all_fields(e):
        if f.kind == "date":
            lines.append("    @Temporal(TemporalType.DATE)")
        if f.kind == "bool" and 8 in traps:
            lines.append('    @Type(type = "yes_no")')
        unique = ", unique = true" if f.name == "code" else ""
        length = f", length = {f.length}" if f.kind == "str" else ""
        nullable = ", nullable = false" if f.name in ("code", "name") or f.kind == "bool" else ""
        lines.append(f'    @Column(name = "{f.column}"{length}{unique}{nullable})')
        lines.append(f"    private {JAVA_TYPES[f.kind]} {f.name};")
        lines.append("")
    lines += [
        "    public Long getId() {",
        "        return id;",
        "    }",
        "",
        "    public void setId(Long id) {",
        "        this.id = id;",
        "    }",
        "",
    ]
    for f in all_fields(e):
        t = JAVA_TYPES[f.kind]
        if f.kind == "date":
            get_body = f"{f.name} == null ? null : new Date({f.name}.getTime())"
            set_body = f"{f.name} == null ? null : new Date({f.name}.getTime())"
        else:
            get_body = set_body = f.name
        lines += [
            f"    public {t} {getter(f)}() {{",
            f"        return {get_body};",
            "    }",
            "",
            f"    public void set{cap(f.name)}({t} {f.name}) {{",
            f"        this.{f.name} = {set_body};",
            "    }",
            "",
        ]
    lines += [
        "    @Override",
        "    public boolean equals(Object other) {",
        "        if (this == other) {",
        "            return true;",
        "        }",
        f"        if (!(other instanceof {e.name})) {{",
        "            return false;",
        "        }",
        f"        return code != null && code.equals((({e.name}) other).code);",
        "    }",
        "",
        "    @Override",
        "    public int hashCode() {",
        "        return code == null ? 0 : code.hashCode();",
        "    }",
        "",
        "    @Override",
        "    public String toString() {",
        f'        return "{e.name}[" + id + ", " + code + "]";',
        "    }",
        "}",
        "",
    ]
    return "\n".join(lines)


def dao_interface(pkg: str, e: Entity) -> str:
    """Interface of the DAO."""
    return f"""package {pkg}.persistence;

import java.util.List;
import {pkg}.domain.{e.name};

/**
 * Data access for {e.name}.
 */
public interface {e.name}Dao extends GenericDao<{e.name}> {{

    {e.name} findByCode(String code);

    List<{e.name}> searchByName(String prefix, int first, int max);

    long countByName(String prefix);
}}
"""


def dao_impl(pkg: str, e: Entity) -> str:
    """Hibernate DAO. The queries are in its base class."""
    return f"""package {pkg}.persistence.hibernate;

import java.util.List;
import org.springframework.stereotype.Repository;
import {pkg}.domain.{e.name};
import {pkg}.persistence.{e.name}Dao;

/**
 * Hibernate implementation of {e.name}Dao.
 */
@Repository("{e.var}Dao")
public class Hibernate{e.name}Dao extends AbstractHibernateDao<{e.name}> implements {e.name}Dao {{

    public Hibernate{e.name}Dao() {{
        super({e.name}.class);
    }}

    @Override
    public {e.name} findByCode(String code) {{
        if (code == null) {{
            return null;
        }}
        return findOneBy("code", code);
    }}

    @Override
    public List<{e.name}> searchByName(String prefix, int first, int max) {{
        return search("name", prefix, first, max);
    }}

    @Override
    public long countByName(String prefix) {{
        return countLike("name", prefix);
    }}
}}
"""


def service_interface(pkg: str, e: Entity) -> str:
    """Interface of the service."""
    return f"""package {pkg}.service;

import java.util.List;
import {pkg}.service.dto.{e.name}Dto;
import {pkg}.service.dto.PageDto;

/**
 * Business operations on {e.name}.
 */
public interface {e.name}Service {{

    {e.name}Dto get(Long id);

    {e.name}Dto getByCode(String code);

    List<{e.name}Dto> list();

    PageDto<{e.name}Dto> search(String prefix, int page, int size);

    {e.name}Dto create({e.name}Dto dto);

    {e.name}Dto update(Long id, {e.name}Dto dto);

    void delete(Long id);
}}
"""


def service_impl(pkg: str, e: Entity) -> str:
    """Service that validates, maps and calls the DAO."""
    return f"""package {pkg}.service.impl;

import java.util.ArrayList;
import java.util.List;
import org.apache.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import {pkg}.domain.{e.name};
import {pkg}.persistence.{e.name}Dao;
import {pkg}.service.NotFoundException;
import {pkg}.service.{e.name}Service;
import {pkg}.service.dto.PageDto;
import {pkg}.service.dto.{e.name}Dto;
import {pkg}.service.mapping.{e.name}Mapper;
import {pkg}.service.validation.{e.name}Validator;
import {pkg}.service.validation.ValidationException;

/**
 * Default {e.name}Service.
 */
@Service("{e.var}Service")
@Transactional
public class {e.name}ServiceImpl implements {e.name}Service {{

    private static final Logger LOG = Logger.getLogger({e.name}ServiceImpl.class);

    private static final int MAX_PAGE_SIZE = 100;

    @Autowired
    private {e.name}Dao {e.var}Dao;

    @Autowired
    private {e.name}Validator {e.var}Validator;

    @Autowired
    private {e.name}Mapper {e.var}Mapper;

    @Override
    @Transactional(readOnly = true)
    public {e.name}Dto get(Long id) {{
        return {e.var}Mapper.toDto(load(id));
    }}

    @Override
    @Transactional(readOnly = true)
    public {e.name}Dto getByCode(String code) {{
        {e.name} entity = {e.var}Dao.findByCode(code);
        if (entity == null) {{
            throw new NotFoundException("{e.name}", code);
        }}
        return {e.var}Mapper.toDto(entity);
    }}

    @Override
    @Transactional(readOnly = true)
    public List<{e.name}Dto> list() {{
        List<{e.name}Dto> out = new ArrayList<{e.name}Dto>();
        for ({e.name} entity : {e.var}Dao.findAll()) {{
            out.add({e.var}Mapper.toDto(entity));
        }}
        return out;
    }}

    @Override
    @Transactional(readOnly = true)
    public PageDto<{e.name}Dto> search(String prefix, int page, int size) {{
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {{
            throw new ValidationException("page must be 0 or more and size between 1 and " + MAX_PAGE_SIZE);
        }}
        String safePrefix = prefix == null ? "" : prefix;
        List<{e.name}Dto> items = new ArrayList<{e.name}Dto>();
        for ({e.name} entity : {e.var}Dao.searchByName(safePrefix, page * size, size)) {{
            items.add({e.var}Mapper.toDto(entity));
        }}
        return new PageDto<{e.name}Dto>(items, page, size, {e.var}Dao.countByName(safePrefix));
    }}

    @Override
    public {e.name}Dto create({e.name}Dto dto) {{
        {e.var}Validator.validate(dto);
        if ({e.var}Dao.findByCode(dto.getCode()) != null) {{
            throw new ValidationException("{e.name} code already exists: " + dto.getCode());
        }}
        {e.name} entity = new {e.name}();
        {e.var}Mapper.copy(dto, entity);
        {e.var}Dao.save(entity);
        LOG.info("created {e.var} " + entity.getId());
        return {e.var}Mapper.toDto(entity);
    }}

    @Override
    public {e.name}Dto update(Long id, {e.name}Dto dto) {{
        {e.var}Validator.validate(dto);
        {e.name} entity = load(id);
        {e.name} sameCode = {e.var}Dao.findByCode(dto.getCode());
        if (sameCode != null && !sameCode.getId().equals(id)) {{
            throw new ValidationException("{e.name} code already exists: " + dto.getCode());
        }}
        {e.var}Mapper.copy(dto, entity);
        {e.var}Dao.update(entity);
        return {e.var}Mapper.toDto(entity);
    }}

    @Override
    public void delete(Long id) {{
        {e.var}Dao.delete(load(id));
        LOG.info("deleted {e.var} " + id);
    }}

    private {e.name} load(Long id) {{
        {e.name} entity = {e.var}Dao.findById(id);
        if (entity == null) {{
            throw new NotFoundException("{e.name}", String.valueOf(id));
        }}
        return entity;
    }}
}}
"""


def validator(pkg: str, e: Entity, traps: set[int]) -> str:
    """Checks of the data that comes in through the API."""
    checks = [
        '        require(dto.getCode() != null && dto.getCode().trim().length() > 0, "code is required");',
        '        require(dto.getCode() == null || dto.getCode().length() <= 20, "code is too long");',
        '        require(StringUtils.isNotBlank(dto.getName()), "name is required");',
        '        require(dto.getName() == null || dto.getName().length() <= 80, "name is too long");',
    ]
    for f in e.fields:
        g = f"dto.{getter(f)}()"
        if f.kind == "str":
            checks.append(f'        require({g} == null || {g}.length() <= {f.length}, "{f.name} is too long");')
        elif f.kind == "int":
            checks.append(f'        require({g} == null || {g} >= 0, "{f.name} must not be negative");')
        elif f.kind == "dec":
            checks.append(f'        require({g} == null || {g}.signum() >= 0, "{f.name} must not be negative");')
        elif f.kind == "date":
            checks.append(f'        require({g} == null || Dates.isIsoDate({g}), "{f.name} must be yyyy-MM-dd");')
    if e.name == "Product":
        checks.append(
            '        require(familyCodes.isValid(dto.getFamilyCode()), "familyCode must contain letters only");'
        )
    extra_import = ""
    extra_field = ""
    if e.name == "Product":
        extra_import = "import org.springframework.beans.factory.annotation.Autowired;\n"
        extra_field = "\n    @Autowired\n    private FamilyCodeValidator familyCodes;\n"
    body = "\n".join(checks)
    return f"""package {pkg}.service.validation;

import org.apache.commons.lang.StringUtils;
{extra_import}import org.springframework.stereotype.Component;
import {pkg}.service.dto.{e.name}Dto;
import {pkg}.support.Dates;

/**
 * Checks a {e.name}Dto before it is stored.
 */
@Component
public class {e.name}Validator {{
{extra_field}
    public void validate({e.name}Dto dto) {{
        if (dto == null) {{
            throw new ValidationException("{e.var} is required");
        }}
{body}
    }}

    private static void require(boolean condition, String message) {{
        if (!condition) {{
            throw new ValidationException(message);
        }}
    }}
}}
"""


def dto(pkg: str, e: Entity) -> str:
    """Object that the API sends and receives. Dates are text."""
    fields = all_fields(e)
    decl = "\n".join(f"    private {DTO_TYPES[f.kind]} {f.name};" for f in fields)
    methods = []
    for f in fields:
        t = DTO_TYPES[f.kind]
        methods.append(f"""    public {t} {getter(f)}() {{
        return {f.name};
    }}

    public void set{cap(f.name)}({t} {f.name}) {{
        this.{f.name} = {f.name};
    }}
""")
    return f"""package {pkg}.service.dto;

import java.math.BigDecimal;

/**
 * {e.name} as exchanged with API clients. Dates are yyyy-MM-dd strings.
 */
public class {e.name}Dto {{

    private Long id;

{decl}

    public Long getId() {{
        return id;
    }}

    public void setId(Long id) {{
        this.id = id;
    }}

{chr(10).join(methods)}}}
"""


def mapper(pkg: str, e: Entity) -> str:
    """Copies between the entity and the DTO."""
    to_dto, copy = [], []
    for f in all_fields(e):
        g = f"{getter(f)}()"
        s = f"set{cap(f.name)}"
        if f.kind == "date":
            to_dto.append(f"        dto.{s}(Dates.format(entity.{g}));")
            copy.append(f"        entity.{s}(Dates.parse(dto.{g}));")
        else:
            to_dto.append(f"        dto.{s}(entity.{g});")
            copy.append(f"        entity.{s}(dto.{g});")
    return f"""package {pkg}.service.mapping;

import org.springframework.stereotype.Component;
import {pkg}.domain.{e.name};
import {pkg}.service.dto.{e.name}Dto;
import {pkg}.support.Dates;

/**
 * Copies between {e.name} and {e.name}Dto.
 */
@Component
public class {e.name}Mapper {{

    public {e.name}Dto toDto({e.name} entity) {{
        {e.name}Dto dto = new {e.name}Dto();
        dto.setId(entity.getId());
{chr(10).join(to_dto)}
        return dto;
    }}

    /** Copies every field except the id. */
    public void copy({e.name}Dto dto, {e.name} entity) {{
{chr(10).join(copy)}
    }}
}}
"""


def controller(pkg: str, e: Entity) -> str:
    """REST controller with the usual operations."""
    return f"""package {pkg}.web.api;

import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import {pkg}.service.{e.name}Service;
import {pkg}.service.dto.PageDto;
import {pkg}.service.dto.{e.name}Dto;
import {pkg}.service.export.{e.name}CsvExporter;

/**
 * REST API for {e.name}.
 */
@RestController
@RequestMapping("/api/{e.path}")
public class {e.name}Controller {{

    @Autowired
    private {e.name}Service {e.var}Service;

    @Autowired
    private {e.name}CsvExporter {e.var}CsvExporter;

    @RequestMapping(method = RequestMethod.GET)
    public List<{e.name}Dto> list() {{
        return {e.var}Service.list();
    }}

    @RequestMapping(value = "/export", method = RequestMethod.GET, produces = "text/csv;charset=UTF-8")
    public String export() {{
        return {e.var}CsvExporter.export({e.var}Service.list());
    }}

    @RequestMapping(value = "/search", method = RequestMethod.GET)
    public PageDto<{e.name}Dto> search(@RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {{
        return {e.var}Service.search(name, page, size);
    }}

    @RequestMapping(value = "/{{id}}", method = RequestMethod.GET)
    public {e.name}Dto get(@PathVariable("id") Long id) {{
        return {e.var}Service.get(id);
    }}

    @RequestMapping(value = "/code/{{code}}", method = RequestMethod.GET)
    public {e.name}Dto getByCode(@PathVariable("code") String code) {{
        return {e.var}Service.getByCode(code);
    }}

    @RequestMapping(method = RequestMethod.POST)
    @ResponseStatus(HttpStatus.CREATED)
    public {e.name}Dto create(@RequestBody {e.name}Dto dto) {{
        return {e.var}Service.create(dto);
    }}

    @RequestMapping(value = "/{{id}}", method = RequestMethod.PUT)
    public {e.name}Dto update(@PathVariable("id") Long id, @RequestBody {e.name}Dto dto) {{
        return {e.var}Service.update(id, dto);
    }}

    @RequestMapping(value = "/{{id}}", method = RequestMethod.DELETE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("id") Long id) {{
        {e.var}Service.delete(id);
    }}
}}
"""


def sample_value(f: Field) -> str:
    """Java expression with a valid value for a field, for the tests."""
    return {
        "str": '"x"',
        "int": "Integer.valueOf(3)",
        "dec": 'new BigDecimal("12.50")',
        "date": '"2024-02-29"',
        "bool": "true",
    }[f.kind]


def validator_test(pkg: str, e: Entity) -> str:
    """JUnit 4 test of the validator."""
    sets = "\n".join(f"        dto.set{cap(f.name)}({sample_value(f)});" for f in e.fields)
    setup_family = ""
    if e.name == "Product":
        setup_family = (
            '        org.springframework.test.util.ReflectionTestUtils.setField(validator, "familyCodes", '
            "new FamilyCodeValidator());\n"
        )
    return f"""package {pkg}.service.validation;

import java.math.BigDecimal;
import org.junit.Before;
import org.junit.Test;
import {pkg}.service.dto.{e.name}Dto;

public class {e.name}ValidatorTest {{

    private {e.name}Validator validator;

    @Before
    public void setUp() {{
        validator = new {e.name}Validator();
{setup_family}    }}

    private static {e.name}Dto valid() {{
        {e.name}Dto dto = new {e.name}Dto();
        dto.setCode("{e.code_prefix}-000999");
        dto.setName("Test {e.name}");
{sets}
        return dto;
    }}

    @Test
    public void acceptsAValid{e.name}() {{
        validator.validate(valid());
    }}

    @Test(expected = ValidationException.class)
    public void rejectsAMissingCode() {{
        {e.name}Dto dto = valid();
        dto.setCode(" ");
        validator.validate(dto);
    }}

    @Test(expected = ValidationException.class)
    public void rejectsAMissingName() {{
        {e.name}Dto dto = valid();
        dto.setName(null);
        validator.validate(dto);
    }}
}}
"""


def mapper_test(pkg: str, e: Entity) -> str:
    """JUnit 4 test of the mapper."""
    sets = "\n".join(f"        dto.set{cap(f.name)}({sample_value(f)});" for f in e.fields)
    return f"""package {pkg}.service.mapping;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;
import org.junit.Test;
import {pkg}.domain.{e.name};
import {pkg}.service.dto.{e.name}Dto;

public class {e.name}MapperTest {{

    private final {e.name}Mapper mapper = new {e.name}Mapper();

    @Test
    public void copiesTheCodeAndNameBothWays() {{
        {e.name}Dto dto = new {e.name}Dto();
        dto.setCode("{e.code_prefix}-000001");
        dto.setName("Mapped");
{sets}
        {e.name} entity = new {e.name}();
        mapper.copy(dto, entity);
        {e.name}Dto back = mapper.toDto(entity);
        assertEquals("{e.code_prefix}-000001", back.getCode());
        assertEquals("Mapped", back.getName());
    }}
}}
"""


def csv_exporter(pkg: str, e: Entity) -> str:
    """Exporter to text with semicolons."""
    fields = all_fields(e)
    header = ";".join(f.name for f in fields)
    cells = []
    for f in fields:
        g = f"dto.{getter(f)}()"
        if f.kind == "bool":
            cells.append(f'        row.append({g} ? "S" : "N");')
        elif f.kind == "str":
            cells.append(f"        row.append(clean({g}));")
        else:
            cells.append(f'        row.append({g} == null ? "" : String.valueOf({g}));')
    body = "\n        row.append(SEPARATOR);\n".join(cells)
    return f"""package {pkg}.service.export;

import java.util.List;
import org.springframework.stereotype.Component;
import {pkg}.service.dto.{e.name}Dto;

/**
 * Exports {e.name} records as semicolon separated text for the spreadsheet users.
 */
@Component
public class {e.name}CsvExporter {{

    public static final String HEADER = "{header}";

    private static final String SEPARATOR = ";";

    public String export(List<{e.name}Dto> items) {{
        StringBuilder out = new StringBuilder(HEADER).append('\\n');
        for ({e.name}Dto dto : items) {{
            out.append(line(dto)).append('\\n');
        }}
        return out.toString();
    }}

    String line({e.name}Dto dto) {{
        StringBuilder row = new StringBuilder();
{body}
        return row.toString();
    }}

    private static String clean(String value) {{
        if (value == null) {{
            return "";
        }}
        return value.replace(SEPARATOR, ",").replace('\\n', ' ').replace('\\r', ' ');
    }}
}}
"""
