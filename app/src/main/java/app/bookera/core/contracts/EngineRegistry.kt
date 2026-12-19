package app.bookera.core.contracts

interface EngineRegistry { fun engineFor(format: BookFormat): DocumentEngine? }
