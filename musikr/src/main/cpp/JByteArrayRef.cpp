/*
 * Copyright (c) 2025 Auxio Project
 * JByteArrayRef.cpp is part of Auxio.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
 
#include "JByteArrayRef.h"

#include <limits>
#include <stdexcept>

#include "util.h"

JByteArrayRef::JByteArrayRef(JNIEnv *env, TagLib::ByteVector &data) : env(env) {
    if (data.size()
            > static_cast<size_t>(std::numeric_limits < jsize > ::max())) {
        throw std::length_error("ByteVector exceeds maximum JNI array size");
    }
    auto size = static_cast<jsize>(data.size());
    array = env->NewByteArray(size);
    if (array == nullptr || env->ExceptionCheck()) {
        throw std::runtime_error("array failed to allocate");
    }
    if (size > 0 && data.data() != nullptr) {
        env->SetByteArrayRegion(array, 0, size,
                reinterpret_cast<const jbyte*>(data.data()));
        checkJniException(env, "SetByteArrayRegion failed");
    }
}

JByteArrayRef::JByteArrayRef(JNIEnv *env, jbyteArray array) : env(env), array(
        array) {
}

JByteArrayRef::~JByteArrayRef() {
    env->DeleteLocalRef(array);
}

TagLib::ByteVector JByteArrayRef::copy() {
    if (array == nullptr) {
        throw std::runtime_error("Cannot copy null byte array");
    }
    jsize length = env->GetArrayLength(array);
    checkJniException(env, "GetArrayLength failed");
    if (length < 0) {
        throw std::runtime_error("Negative byte array length");
    }
    TagLib::ByteVector byteVector(static_cast<unsigned int>(length), 0);
    if (length > 0) {
        env->GetByteArrayRegion(array, 0, length,
                reinterpret_cast<jbyte*>(byteVector.data()));
        checkJniException(env, "GetByteArrayRegion failed");
    }
    return byteVector;
}

jbyteArray& JByteArrayRef::operator*() {
    return array;
}

