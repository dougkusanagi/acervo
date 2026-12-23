"""Funções executadas em outro processo pelos testes de app/processos.py."""

import os
import time
from pathlib import Path


def pid(espera=0.0):
    time.sleep(espera)
    return os.getpid()


def dobro(n):
    return n * 2


def falhar():
    raise ValueError("entrada ruim")


def cair_uma_vez(marca):
    if not Path(marca).exists():
        Path(marca).touch()
        os._exit(9)
    return "recuperado"


def cair_sempre():
    os._exit(9)


def travar(marca):
    Path(marca).write_text(str(os.getpid()))
    time.sleep(60)
