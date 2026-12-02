# Third-Party Notices

PhyWorks uses the upstream de.fabmax:physx-jni:2.2.2 Java bindings and matching
native classifiers from Maven Central. No recovered PhysicsMod mod implementation
is included. The bindings correspond to PhysX 5.2.1. The upstream tag's NOTICE
still calls its bundled SDK PhysX 5.1; that text is not a runtime version check.

Sources:

- https://github.com/fabmax/physx-jni/tree/v2.2.2
- https://github.com/fabmax/physx-jni/blob/v2.2.2/LICENSE
- https://github.com/fabmax/physx-jni/blob/v2.2.2/NOTICE.md

## physx-jni

MIT License

Copyright (c) 2021 Max Thiele

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## NVIDIA PhysX

The following terms are reproduced from the pinned physx-jni NOTICE:

Copyright (c) 2022 NVIDIA Corporation. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions
are met:

- Redistributions of source code must retain the above copyright
  notice, this list of conditions and the following disclaimer.
- Redistributions in binary form must reproduce the above copyright
  notice, this list of conditions and the following disclaimer in the
  documentation and/or other materials provided with the distribution.
- Neither the name of NVIDIA CORPORATION nor the names of its
  contributors may be used to endorse or promote products derived
  from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS "AS IS" AND ANY
EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR
CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL,
EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY
OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

## Manifold

The optional PhyWorks geometry native statically links Manifold 3.5.4,
commit ce50d78021d64507f89e8c9fc2c2e51018117857 from
https://github.com/elalish/manifold. Copyright The Manifold Authors.
Manifold is distributed under Apache License 2.0. Its full license is included
at META-INF/licenses/Manifold-LICENSE.txt in the mod JAR and at
native/licenses/Manifold-LICENSE.txt in the source tree.

The pinned source includes its adapted public-domain linalg library by Sterling
Orsten (https://github.com/sgorsten/linalg), with contributions acknowledged by
the upstream header. No Manifold source is modified by PhyWorks.
