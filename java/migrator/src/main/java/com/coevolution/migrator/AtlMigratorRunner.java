package com.coevolution.migrator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.EcoreResourceFactoryImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.eclipse.m2m.atl.emftvm.EmftvmFactory;
import org.eclipse.m2m.atl.emftvm.compiler.AtlToEmftvmCompiler;
import org.eclipse.m2m.atl.emftvm.util.DefaultModuleResolver;
import org.eclipse.m2m.atl.emftvm.impl.resource.EMFTVMResourceFactoryImpl;

public class AtlMigratorRunner {

    public static void runAtl(String moduleName,
                              String moduleFolder,
                              String sourceEcorePath,
                              String targetEcorePath,
                              String sourceXmiPath,
                              String outputXmiPath,
                              String sourceAlias,
                              String targetAlias) throws Exception {

        System.out.println("[ATL] Starting EMFTVM migration...");
        System.out.println("[ATL] Module      : " + moduleName);
        System.out.println("[ATL] Folder      : " + moduleFolder);
        System.out.println("[ATL] Source MM   : " + sourceEcorePath);
        System.out.println("[ATL] Target MM   : " + targetEcorePath);
        System.out.println("[ATL] Source XMI  : " + sourceXmiPath);
        System.out.println("[ATL] Output XMI  : " + outputXmiPath);

        var validator = new XmiConformanceValidator();
        File sourceEcore = new File(sourceEcorePath);
        File targetEcore = new File(targetEcorePath);
        var validation = validator.validateFile(new File(sourceXmiPath), sourceEcore);
        if (!validation.valid) {
            throw new IOException("Invalid source XMI: " + String.join("; ", validation.errors));
        }

        var sourceResources = createResourceSet();
        var targetResources = createResourceSet();
        var sourceSchema = sourceResources.getResource(fileUri(sourceEcorePath), true);
        var targetSchema = targetResources.getResource(fileUri(targetEcorePath), true);
        for (EObject root : sourceSchema.getContents()) registerPackages(sourceResources, root);
        for (EObject root : targetSchema.getContents()) registerPackages(targetResources, root);

        var factory = EmftvmFactory.eINSTANCE;
        var inMetaModel = factory.createMetamodel();
        inMetaModel.setResource(sourceSchema);
        var outMetaModel = factory.createMetamodel();
        outMetaModel.setResource(targetSchema);
        var inModel = factory.createModel();
        inModel.setResource(sourceResources.getResource(fileUri(sourceXmiPath), true));
        var outModel = factory.createModel();
        var outModelRes = targetResources.createResource(fileUri(outputXmiPath));
        outModel.setResource(outModelRes);

        var env = factory.createExecEnv();
        env.registerMetaModel(sourceAlias, inMetaModel);
        env.registerMetaModel(targetAlias, outMetaModel);
        env.registerInputModel("IN", inModel);
        env.registerOutputModel("OUT", outModel);

        String moduleUri = fileUri(moduleFolder).appendSegment("").toString();
        var moduleResources = new ResourceSetImpl();
        moduleResources.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("emftvm", new EMFTVMResourceFactoryImpl());
        env.loadModule(new DefaultModuleResolver(moduleUri, moduleResources), moduleName);
        env.run(null);

        Path output = Path.of(outputXmiPath).toAbsolutePath();
        Files.createDirectories(output.getParent());
        Path staged = Files.createTempFile(output.getParent(), ".atl-", ".xmi");
        try {
            try (var stream = Files.newOutputStream(staged)) {
                outModelRes.save(stream, Collections.emptyMap());
            }
            var result = validator.validateFile(staged.toFile(), targetEcore);
            if (!result.valid) {
                throw new IOException("Invalid target XMI: " + String.join("; ", result.errors));
            }
            Files.move(staged, output, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(staged);
        }

        System.out.println("[ATL] Migration completed");
        System.out.println("[ATL] Output saved: " + outputXmiPath);
    }

    private static URI fileUri(String path) {
        return URI.createFileURI(new File(path).getAbsolutePath());
    }

    private static ResourceSet createResourceSet() {
        var resources = new ResourceSetImpl();
        var factories = resources.getResourceFactoryRegistry().getExtensionToFactoryMap();
        factories.put("ecore", new EcoreResourceFactoryImpl());
        factories.put("xmi", new XMIResourceFactoryImpl());
        return resources;
    }

    private static void registerPackages(ResourceSet resources, EObject root) {
        if (root instanceof EPackage) {
            EPackage pkg = (EPackage) root;
            resources.getPackageRegistry().put(pkg.getNsURI(), pkg);
            for (EPackage child : pkg.getESubpackages()) registerPackages(resources, child);
        }
    }

    private static void compile(Path source, Path target) throws IOException {
        try (var reader = Files.newBufferedReader(source)) {
            var problems = new AtlToEmftvmCompiler().compile(reader, target.toString());
            if (problems.length > 0) {
                throw new IOException("ATL compiler diagnostics: " + Arrays.stream(problems)
                        .map(Object::toString).collect(Collectors.joining(System.lineSeparator())));
            }
        }
        if (!Files.isRegularFile(target)) throw new IOException("ATL compiler did not write " + target);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 8 && !(args.length == 9 && "--compile".equals(args[8]))) {
            System.err.println("Usage:");
            System.err.println("java AtlMigratorRunner <moduleName> <moduleFolder> <sourceEcore> <targetEcore> <sourceXmi> <outputXmi> <sourceAlias> <targetAlias> [--compile]");
            System.exit(1);
        }

        if (args.length == 9) {
            Path moduleFolder = Path.of(args[1]);
            Path compiled = Files.createTempDirectory("coevolution-atl-");
            Path bytecode = compiled.resolve(args[0] + ".emftvm");
            try {
                compile(moduleFolder.resolve(args[0] + ".atl"), bytecode);
                runAtl(args[0], compiled.toString(), args[2], args[3], args[4],
                        args[5], args[6], args[7]);
            } finally {
                Files.deleteIfExists(bytecode);
                Files.deleteIfExists(compiled);
            }
            return;
        }
        runAtl(
                args[0],
                args[1],
                args[2],
                args[3],
                args[4],
                args[5],
                args[6],
                args[7]
        );
    }
}

