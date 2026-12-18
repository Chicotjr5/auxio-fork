/*
 * Copyright (c) 2025 Auxio Project
 * JStringRef.cpp is part of Auxio.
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
 
#include "JStringRef.h"

#include <cstdint>
#include <limits>
#include <stdexcept>

#include "util.h"

JStringRef::JStringRef(JNIEnv *env, jstring jString) : env(env), string(jString) {
}

JStringRef::JStringRef(JNIEnv *env, const TagLib::String string) : env(env), string(
        nullptr) {
    if (string.isEmpty()) {
        jchar empty = 0;
        this->string = env->NewString(&empty, 0);
    } else {
        uint16_t endianProbe = 1;
        bool isBigEndian = *reinterpret_cast<const uint8_t*>(&endianProbe) == 0;
        TagLib::ByteVector utf16 = string.data(
                isBigEndian ?
                        TagLib::String::UTF16BE : TagLib::String::UTF16LE);
        size_t len = utf16.size() / 2;
        if (len > static_cast<size_t>(std::numeric_limits < jsize > ::max())) {
            throw std::length_error("String exceeds maximum JNI length");
        }
        this->string = env->NewString(
                reinterpret_cast<const jchar*>(utf16.data()),
                static_cast<jsize>(len));
    }
    if (this->string == nullptr || env->ExceptionCheck()) {
        throw std::runtime_error("Failed to allocate Java String");
    }
}

JStringRef::~JStringRef() {
    env->DeleteLocalRef(string);
}

TagLib::String JStringRef::copy() {
    if (string == nullptr) {
        throw std::runtime_error("Cannot copy null Java String");
    }
    const char *chars = env->GetStringUTFChars(string, nullptr);
    if (chars == nullptr || env->ExceptionCheck()) {
        if (chars != nullptr) {
            env->ReleaseStringUTFChars(string, chars);
        }
        throw std::runtime_error(
                "Failed to get UTF-8 characters from Java String");
    }
    TagLib::String result(chars, TagLib::String::UTF8);
    env->ReleaseStringUTFChars(string, chars);
    return result;
}

jstring& JStringRef::operator*() {
    return string;
}
