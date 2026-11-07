package com.modulamobile.modpack

open class ModpackException(message: String, cause: Throwable? = null) : Exception(message, cause)

class ModpackValidationException(message: String) : ModpackException(message)

class ModpackStorageException(message: String) : ModpackException(message)

class ModCollisionException(message: String) : ModpackException(message)

class InstanceBusyException(message: String) : ModpackException(message)

class TransactionException(message: String, cause: Throwable? = null) : ModpackException(message, cause)

