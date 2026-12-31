import { defineConfig } from '@playwright/test'
import { hashSync } from 'bcryptjs'

const backend = 'http://127.0.0.1:18081'
const baseURL = 'http://127.0.0.1:15173'

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.pw.ts',
  workers: 1,
  use: {
    baseURL,
    channel:
      process.env.PW_CHANNEL ||
      (process.platform === 'win32' ? 'msedge' : 'chromium'),
    viewport: { width: 390, height: 844 },
  },
  webServer: [
    {
      command:
        process.platform === 'win32'
          ? 'mvnw.cmd -q -Dspring-boot.run.useTestClasspath=true spring-boot:run'
          : './mvnw -q -Dspring-boot.run.useTestClasspath=true spring-boot:run',
      cwd: '../backend',
      url: backend + '/actuator/health',
      timeout: 120000,
      env: {
        SERVER_ADDRESS: '127.0.0.1',
        SERVER_PORT: '18081',
        SPRING_PROFILES_ACTIVE: 'e2e',
        SPRING_DATASOURCE_URL: 'jdbc:tc:postgresql:16:///station_tests',
        SPRING_DATASOURCE_DRIVER_CLASS_NAME:
          'org.testcontainers.jdbc.ContainerDatabaseDriver',
        SPRING_JPA_DATABASE_PLATFORM: 'org.hibernate.dialect.PostgreSQLDialect',
        SPRING_JPA_HIBERNATE_DDL_AUTO: 'validate',
        SPRING_FLYWAY_ENABLED: 'true',
        SPRING_FLYWAY_LOCATIONS:
          'classpath:db/migration,filesystem:../frontend/e2e/db',
        SPRING_H2_CONSOLE_ENABLED: 'false',
        APP_ADMIN_PASSWORDHASH: hashSync('Test-admin!', 4),
        PIN_F_HASH: hashSync('012345', 4),
        PIN_M_HASH: hashSync('234567', 4),
        PIN_GRILL_HASH: hashSync('345678', 4),
      },
    },
    {
      command: 'npm run dev -- --host 127.0.0.1 --port 15173 --strictPort',
      url: baseURL,
      env: { API_TARGET: backend },
    },
  ],
})
