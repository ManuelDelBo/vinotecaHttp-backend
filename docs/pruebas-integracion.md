# Pruebas de integración

Las pruebas del paquete `com.utn.corralon.integration` usan un **MySQL 8.0
real** (locks de InnoDB, aislamiento REPEATABLE READ). No usan Docker ni
Testcontainers.

## Base exclusiva

| | |
|---|---|
| Instancia | `mysqld` propio, **no** el servicio MySQL80 ni la base de desarrollo |
| Carpeta | `%USERPROFILE%\mysql-it` (datos, `my.ini`, logs, contraseñas) — fuera de los repositorios |
| Dirección | `127.0.0.1:3316` (sin protocolo X) |
| Esquema | `corralon_it_test` |
| Usuario | `corralon_it`, con permisos solo sobre `corralon_it_test` |
| Contraseña | `%USERPROFILE%\mysql-it\it_db_password.pw`; se pasa por `IT_DB_PASSWORD` |

Las pruebas crean y borran el esquema (`ddl-auto=create-drop`).

## Seguridad: nunca la base de desarrollo

`IntegrationTestDatabase` valida antes de arrancar Spring y se niega
(excepción con la causa) si:

- el host no es `127.0.0.1` o `localhost`;
- el puerto es **3306** (MySQL80) o **3307** (desarrollo);
- el esquema no termina en `_test`;
- el usuario es `root` o falta `IT_DB_PASSWORD`;
- el servidor no responde con el puerto y el esquema configurados.

Si la base no está disponible las pruebas **fallan**, nunca se saltean. Estas
reglas tienen pruebas propias (`IntegrationTestDatabaseTest`). Además, el
usuario de tests no tiene permisos sobre ninguna otra base.

## Cómo ejecutarlas

```powershell
.\scripts\it-db.ps1 start
.\scripts\it-db.ps1 maven -B -ntp verify -Pintegration
# solo concurrencia:
.\scripts\it-db.ps1 maven -B -ntp verify -Pintegration "-Dtest=CheckoutConcurrencyIntegrationTest,VariantLockFreshnessIntegrationTest,VariantEditStockIntegrationTest,UsersAndPasswordsIntegrationTest"
.\scripts\it-db.ps1 stop
```

(`MAVEN_CMD` permite indicar otro ejecutable de Maven.)

El build normal (`mvn test` / `mvn package`) **excluye** el paquete
`integration`: corre solo las pruebas unitarias y no necesita base.

## Qué cubren las pruebas de integración

Concurrencia y stock (checkout, bloqueo de variantes, ajuste de stock, pagar contra vencer), pedidos y pendientes, carrito, catálogo público, seguridad y permisos, usuarios y contraseñas (último administrador, edición, cambio, recuperación), validaciones y errores HTTP reales, alta atómica de productos, imágenes (permisos, contenido, límites y limpieza), propiedad de direcciones y exposición de Swagger en desarrollo.

## Verificación del esquema SQL

`scripts/verify-schema.ps1` usa un esquema aparte (`corralon_it_schema_test`) de la misma instancia: recrea la línea base, comprueba que `ddl-auto=validate` falla, aplica `db/manual/etapa2` y comprueba que pasa. `SchemaValidationTest` (paquete `schemacheck`) queda fuera de los perfiles de Maven a propósito: necesita ese esquema ya preparado.

## Crear la instancia desde cero

1. Crear `%USERPROFILE%\mysql-it` (debe no existir o estar vacía) con un
   `my.ini` propio: `port=3316`, `bind-address=127.0.0.1`, `mysqlx=OFF`,
   `datadir` y `log-error` dentro de esa carpeta.
2. `mysqld --defaults-file=<ini> --initialize-insecure`.
3. Arrancarla (`scripts\it-db.ps1 start`) y, con el cliente
   `mysql --no-defaults --protocol=TCP --host=127.0.0.1 --port=3316 --user=root`,
   crear `corralon_it_test`, el usuario `corralon_it` con
   `GRANT ALL ON corralon_it_test.*` y poner contraseña a `root`.
4. Guardar las contraseñas en `root.pw` e `it_db_password.pw` dentro de la
   carpeta.
