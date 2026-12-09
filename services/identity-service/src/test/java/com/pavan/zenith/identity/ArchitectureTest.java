package com.pavan.zenith.identity;

import com.pavan.zenith.testing.architecture.ZenithArchitectureRules;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;

// The whole architecture suite from platform-testing, pointed at THIS
// service's packages. Same rules as catalog-service - domain imports no
// framework, use cases never touch adapters, no field injection, and the
// rest - enforced here from day one, while the service is still nearly
// empty. The rules carry allowEmptyShould(true) precisely so a newborn
// service with empty layers passes them until real classes arrive.
@AnalyzeClasses(
    packages = "com.pavan.zenith.identity",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest extends ZenithArchitectureRules {}
