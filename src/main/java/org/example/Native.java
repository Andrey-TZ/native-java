package org.example;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

public class Native {
    private static final Map<Class<?>, MemoryLayout> LAYOUTS = Map.of(
            int.class, ValueLayout.JAVA_INT,
            long.class, ValueLayout.JAVA_LONG,
            float.class, ValueLayout.JAVA_FLOAT,
            double.class, ValueLayout.JAVA_DOUBLE,
            String.class, ValueLayout.ADDRESS
    );

    public static <T> T load(String library, Class<T> api) {
        if (!api.isInterface()) {
            throw new IllegalArgumentException(
                    "Expected an interface: " + api.getName()
            );
        }

        var symbolLookup = SymbolLookup.libraryLookup(library, Arena.ofAuto());
        var linker = Linker.nativeLinker();

        Method[] methods = api.getMethods();

        Map<Method, MethodHandle> methodToHandle = new HashMap<>();

        for (Method method : methods) {
            var methodHandle = createMethodHandle(method, symbolLookup, linker);
            methodToHandle.put(method, methodHandle);
        }

        InvocationHandler invocationHandler = (proxy, method, args) -> {
            var methodHandle = methodToHandle.get(method);
            if (methodHandle == null)
                throw new UnsupportedOperationException("Method " + method.getName() + " in class " + api.getName() + " currently isn't supported");

            if (args == null) return methodHandle.invokeWithArguments();
            try (var arena = Arena.ofConfined()) {
                processArgs(arena, args);
                return methodHandle.invokeWithArguments(args);
            }
        };

        var proxy = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, invocationHandler);
        return api.cast(proxy);
    }

    private static void processArgs(Arena arena, Object[] args) {
            for (int i = 0; i < args.length; i++) {
                if (args[i] == null)
                    throw new IllegalArgumentException("Argument cannot be null");

                if (args[i] instanceof String text) {
                    if (text.chars().anyMatch(c -> c == 0 || c > 127))
                        throw new IllegalArgumentException("Expected ASCII without NUL");

                    args[i] = arena.allocateFrom(text);
                }
            }
    }

    private static MethodHandle createMethodHandle(Method method, SymbolLookup symbolLookup, Linker linker) {
        var returnType = method.getReturnType();
        var parameterTypes = method.getParameterTypes();
        MemoryLayout[] parameters = convertParametersTypes(parameterTypes);

        FunctionDescriptor signature = createFunctionSignature(returnType, parameters);
        MemorySegment segment = symbolLookup.findOrThrow(getNativeMethodName(method));

        return linker.downcallHandle(segment, signature);
    }

    private static MemoryLayout[] convertParametersTypes(Class<?>[] parameterTypes) {
        MemoryLayout[] parameters = new MemoryLayout[parameterTypes.length];

        for (int i = 0; i < parameterTypes.length; i++) {
            if (!LAYOUTS.containsKey(parameterTypes[i]))
                throw new UnsupportedOperationException("Type " + parameterTypes[i] + " currently isn't supported");
            parameters[i] = LAYOUTS.get(parameterTypes[i]);
        }

        return parameters;
    }

    private static String getNativeMethodName(Method method){
        var nativeName = method.getAnnotation(NativeName.class);
        if (nativeName != null) {
            return nativeName.value();
        }
        return method.getName();
    }

    private static FunctionDescriptor createFunctionSignature(Class<?> returnType, MemoryLayout[] parameters) {
        if (returnType.equals(void.class)) {
            return FunctionDescriptor.ofVoid(parameters);
        } else {
            if (!LAYOUTS.containsKey(returnType) || returnType == String.class)
                throw new UnsupportedOperationException("Type " + returnType + " currently isn't supported");
            return FunctionDescriptor.of(LAYOUTS.get(returnType), parameters);
        }
    }
}
