#!/bin/bash

# =============================================================================
# TaskMaster — Script de arranque
# Compila el JAR del backend si no existe o si el código ha cambiado y arranca el frontend JavaFX.
# El frontend se encarga de lanzar el backend y de detenerlo al cerrarse.
# =============================================================================

cd "$(dirname "$0")" || exit 1

BACKEND_JAR="taskmaster-backend/target/taskmaster-0.0.1-SNAPSHOT.jar"

echo ""
echo "╔══════════════════════════════════╗"
echo "║   TaskMaster — Iniciando         ║"
echo "╚══════════════════════════════════╝"
echo ""

# Devuelve 0 si hay que compilar el JAR del backend: no existe, o algo de
# src/ o el pom.xml es más reciente que él.
backend_necesita_compilar() {
    [ ! -f "$BACKEND_JAR" ] && return 0
    [ -n "$(find taskmaster-backend/src taskmaster-backend/pom.xml -newer "$BACKEND_JAR" -print -quit)" ]
}

if backend_necesita_compilar; then
    if [ -f "$BACKEND_JAR" ]; then
        echo "El backend ha cambiado desde la última compilación; recompilando..."
    else
        echo "Compilando backend (la primera vez puede tardar unos minutos)..."
    fi
    (cd taskmaster-backend && ./mvnw -q -B package -DskipTests) || {
        echo "✗ No se pudo compilar el backend."
        echo "  Para ver el detalle: cd taskmaster-backend && ./mvnw package -DskipTests"
        exit 1
    }
    echo "✓ Backend compilado"
fi

# Arranca el frontend (bloquea hasta que el usuario cierra la app)
echo "Arrancando TaskMaster..."
cd taskmaster-frontend || exit 1
./mvnw -q -B javafx:run || {
    codigo=$?
    echo ""
    echo "✗ TaskMaster terminó con un error (código $codigo)."
    echo "  Para ver el detalle: cd taskmaster-frontend && ./mvnw javafx:run"
    exit "$codigo"
}

echo ""
echo "✓ TaskMaster cerrado."
echo ""
