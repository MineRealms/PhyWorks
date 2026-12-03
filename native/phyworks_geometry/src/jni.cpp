#include "geometry.hpp"
#include "solid.hpp"
#include "impact.hpp"
#include <jni.h>
#include <memory>
#include <mutex>
#include <unordered_map>
#include <stdexcept>
#include <cmath>
#include <limits>

namespace {
std::mutex mutex;
std::unordered_map<jlong,std::shared_ptr<const phyworks::Geometry>> objects;
std::unordered_map<jlong,std::shared_ptr<phyworks::Solid>> solids;
jlong next=1, next_solid=1;
void failure(JNIEnv* env,const char* type,const char* message) { env->ThrowNew(env->FindClass(type),message); }
template<class F> jlong create(JNIEnv* env,F make) {
    try {
        auto geometry=std::make_shared<phyworks::Geometry>(make());std::lock_guard<std::mutex> lock(mutex);
        if(next<=0||next==std::numeric_limits<jlong>::max()||objects.size()>=4096)
            throw std::runtime_error("Geometry handle budget reached");
        jlong handle=next++;objects.emplace(handle,std::move(geometry));return handle;
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return 0;
}
std::vector<float> floats(JNIEnv* env,jfloatArray data,jsize max) {
    if(!data)throw std::invalid_argument("Missing geometry array");
    jsize count=env->GetArrayLength(data);if(count>max)throw std::invalid_argument("Geometry budget exceeded");
    std::vector<float> result(count);env->GetFloatArrayRegion(data,0,count,result.data());return result;
}
std::shared_ptr<phyworks::Solid> solid(jlong handle) {
    std::lock_guard<std::mutex> lock(mutex);
    auto found=solids.find(handle);
    if(found==solids.end())throw std::invalid_argument("Solid handle is closed");
    return found->second;
}
std::vector<int32_t> indices(JNIEnv* env,jintArray data,jsize max) {
    if(!data)throw std::invalid_argument("Missing triangle array");
    jsize count=env->GetArrayLength(data);if(count>max)throw std::invalid_argument("Triangle budget exceeded");
    std::vector<int32_t> result(count);env->GetIntArrayRegion(data,0,count,result.data());return result;
}
jfloatArray packed(JNIEnv* env,const phyworks::MeshData& mesh) {
    if(mesh.vertices.size()>2250000||mesh.triangles.size()>750000)
        throw std::runtime_error("CSG export exceeds the JNI transfer budget");
    std::vector<jfloat> values;values.reserve(3+mesh.vertices.size()+mesh.triangles.size());
    values.push_back(static_cast<jfloat>(mesh.vertices.size()/3));
    values.push_back(static_cast<jfloat>(mesh.triangles.size()));
    values.push_back(static_cast<jfloat>(mesh.volume));
    values.insert(values.end(),mesh.vertices.begin(),mesh.vertices.end());
    for(int32_t index:mesh.triangles)values.push_back(static_cast<jfloat>(index));
    jfloatArray result=env->NewFloatArray(static_cast<jsize>(values.size()));
    if(result)env->SetFloatArrayRegion(result,0,static_cast<jsize>(values.size()),values.data());
    return result;
}
}
extern "C" {
JNIEXPORT jint JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_abi(JNIEnv*,jclass) {return 5;}
JNIEXPORT jdoubleArray JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_localImpact(JNIEnv* env,jclass,jdoubleArray input){
    try{
        if(!input||env->GetArrayLength(input)!=13)throw std::invalid_argument("Local impact expects 13 values");
        std::array<double,13> values{};env->GetDoubleArrayRegion(input,0,13,values.data());
        auto output=phyworks::local_impact(values);auto result=env->NewDoubleArray(14);
        if(result)env->SetDoubleArrayRegion(result,0,14,output.data());return result;
    }catch(const std::invalid_argument& error){failure(env,"java/lang/IllegalArgumentException",error.what());}
    catch(const std::exception& error){failure(env,"java/lang/IllegalStateException",error.what());}return nullptr;
}
JNIEXPORT jlong JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_createMesh(JNIEnv* env,jclass,jfloatArray vertices,jintArray indices) {
    return create(env,[&]{
        auto values=floats(env,vertices,6000000);
        if(!indices)throw std::invalid_argument("Missing indices");
        jsize count=env->GetArrayLength(indices);if(count>6000000)throw std::invalid_argument("Index budget exceeded");
        std::vector<int32_t> faces(count);env->GetIntArrayRegion(indices,0,count,faces.data());
        return phyworks::Geometry::mesh(std::move(values),std::move(faces));
    });
}
JNIEXPORT jlong JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_createBoxes(JNIEnv* env,jclass,jfloatArray bounds) {
    return create(env,[&]{return phyworks::Geometry::boxes(floats(env,bounds,4096*6));});
}
JNIEXPORT void JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_destroy(JNIEnv*,jclass,jlong handle) {
    std::lock_guard<std::mutex> lock(mutex);objects.erase(handle);
}
JNIEXPORT void JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_project(JNIEnv* env,jclass,jlong handle,jdoubleArray points,jdoubleArray output) {
    try {
        if (!points || !output) throw std::invalid_argument("Missing projection arrays");
        jsize count = env->GetArrayLength(points);
        if (count%6 || count > 8192*6 || env->GetArrayLength(output) != count/6*5)
            throw std::invalid_argument("Invalid projection batch");
        std::shared_ptr<const phyworks::Geometry> geometry;
        { std::lock_guard<std::mutex> lock(mutex); auto found = objects.find(handle);
            if (found == objects.end()) throw std::invalid_argument("Geometry handle is closed"); geometry = found->second; }
        std::vector<double> input(count), result(count/6*5);
        env->GetDoubleArrayRegion(points, 0, count, input.data());
        for (jsize i = 0; i < count/6; ++i) {
            const double* p = &input[i*6];
            auto projected = geometry->project({p[0],p[1],p[2]}, {p[3],p[4],p[5]});
            result[i*5] = projected.triangle; result[i*5+1] = projected.distance_squared;
            for (int j = 0; j < 3; ++j) result[i*5+2+j] = projected.weights[j];
        }
        env->SetDoubleArrayRegion(output, 0, static_cast<jsize>(result.size()), result.data());
    } catch (const std::invalid_argument& e) { failure(env,"java/lang/IllegalArgumentException",e.what()); }
    catch (const std::exception& e) { failure(env,"java/lang/IllegalStateException",e.what()); }
}
JNIEXPORT void JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_query(JNIEnv* env,jclass,jlong handle,jdoubleArray rays,jdoubleArray output) {
    try {
        if(!rays||!output)throw std::invalid_argument("Missing query arrays");
        jsize count=env->GetArrayLength(rays);
        if(count%7||count>8192*7||env->GetArrayLength(output)!=count/7)throw std::invalid_argument("Invalid query batch");
        std::shared_ptr<const phyworks::Geometry> geometry;
        {std::lock_guard<std::mutex> lock(mutex);auto found=objects.find(handle);
            if(found==objects.end())throw std::invalid_argument("Geometry handle is closed");geometry=found->second;}
        std::vector<double> input(count),result(count/7);
        env->GetDoubleArrayRegion(rays,0,count,input.data());
        for(jsize i=0;i<count/7;++i) {const double* r=&input[i*7];result[i]=geometry->exit_distance({{r[0],r[1],r[2]},{r[3],r[4],r[5]},r[6]});}
        env->SetDoubleArrayRegion(output,0,count/7,result.data());
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
}
JNIEXPORT void JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_raycast(JNIEnv* env,jclass,jlong handle,jdoubleArray rays,jdoubleArray output) {
    try {
        if(!rays||!output)throw std::invalid_argument("Missing surface ray arrays");
        jsize count=env->GetArrayLength(rays);
        if(count%7||count>8192*7||env->GetArrayLength(output)!=count)throw std::invalid_argument("Invalid surface ray batch");
        std::shared_ptr<const phyworks::Geometry> geometry;
        {std::lock_guard<std::mutex> lock(mutex);auto found=objects.find(handle);
            if(found==objects.end())throw std::invalid_argument("Geometry handle is closed");geometry=found->second;}
        std::vector<double> input(count),result(count);
        env->GetDoubleArrayRegion(rays,0,count,input.data());
        for(jsize i=0;i<count;i+=7){
            const double* r=&input[i];auto contact=geometry->raycast({{r[0],r[1],r[2]},{r[3],r[4],r[5]},r[6]});
            result[i]=contact.distance;result[i+1]=contact.position.x;result[i+2]=contact.position.y;result[i+3]=contact.position.z;
            result[i+4]=contact.normal.x;result[i+5]=contact.normal.y;result[i+6]=contact.normal.z;
        }
        env->SetDoubleArrayRegion(output,0,count,result.data());
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
}
JNIEXPORT jlong JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_createSolid(JNIEnv* env,jclass,jfloatArray vertices,jintArray triangles) {
    try {
        auto shape=std::make_shared<phyworks::Solid>(floats(env,vertices,2250000),indices(env,triangles,750000));
        std::lock_guard<std::mutex> lock(mutex);
        if(next_solid<=0||next_solid==std::numeric_limits<jlong>::max()||solids.size()>=4096)
            throw std::runtime_error("Solid handle budget reached");
        jlong handle=next_solid++;solids.emplace(handle,std::move(shape));return handle;
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return 0;
}
JNIEXPORT jdouble JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_cutTunnel(JNIEnv* env,jclass,jlong handle,jdoubleArray parameters) {
    try {
        if(!parameters||env->GetArrayLength(parameters)!=9)throw std::invalid_argument("Tunnel parameters must have nine values");
        jdouble values[9];env->GetDoubleArrayRegion(parameters,0,9,values);
        for(double value:values)if(!std::isfinite(value))throw std::invalid_argument("Nonfinite tunnel parameter");
        double segments=values[8];
        if(std::floor(segments)!=segments||segments<8||segments>64)throw std::invalid_argument("Tunnel segments must be an integer from 8 to 64");
        return solid(handle)->subtract_tunnel({values[0],values[1],values[2]},
                {values[3],values[4],values[5]},values[6],values[7],static_cast<int>(segments));
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return 0;
}
JNIEXPORT jdouble JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_raiseRim(JNIEnv* env,jclass,jlong handle,jdoubleArray parameters) {
    try {
        if(!parameters||env->GetArrayLength(parameters)!=10)throw std::invalid_argument("Rim parameters must have ten values");
        jdouble values[10];env->GetDoubleArrayRegion(parameters,0,10,values);
        for(double value:values)if(!std::isfinite(value))throw std::invalid_argument("Nonfinite rim parameter");
        if(std::floor(values[9])!=values[9]||values[9]<8||values[9]>64)throw std::invalid_argument("Invalid rim segment budget");
        return solid(handle)->raise_rim({values[0],values[1],values[2]},{values[3],values[4],values[5]},
                values[6],values[7],values[8],static_cast<int>(values[9]));
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return 0;
}
JNIEXPORT jdouble JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_solidVolume(JNIEnv* env,jclass,jlong handle) {
    try{return solid(handle)->volume();}
    catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return 0;
}
JNIEXPORT jlong JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_copySolid(JNIEnv* env,jclass,jlong handle) {
    try {
        auto copied = std::make_shared<phyworks::Solid>(solid(handle)->copy());
        std::lock_guard<std::mutex> lock(mutex);
        if (next_solid <= 0 || next_solid == std::numeric_limits<jlong>::max() || solids.size() >= 4096)
            throw std::runtime_error("Solid handle budget reached");
        jlong result = next_solid++; solids.emplace(result, std::move(copied)); return result;
    } catch (const std::invalid_argument& e) { failure(env,"java/lang/IllegalArgumentException",e.what()); }
    catch (const std::exception& e) { failure(env,"java/lang/IllegalStateException",e.what()); }
    return 0;
}
JNIEXPORT jfloatArray JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_exportSolid(JNIEnv* env,jclass,jlong handle) {
    try{return packed(env,solid(handle)->export_mesh());}
    catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return nullptr;
}
JNIEXPORT jlongArray JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_splitByPlane(JNIEnv* env,jclass,jlong handle,jdoubleArray parameters) {
    try {
        if(!parameters||env->GetArrayLength(parameters)!=4)throw std::invalid_argument("Plane parameters must have four values");
        jdouble values[4];env->GetDoubleArrayRegion(parameters,0,4,values);
        for(double value:values)if(!std::isfinite(value))throw std::invalid_argument("Nonfinite plane parameter");
        auto pieces=solid(handle)->split_by_plane({values[0],values[1],values[2]},values[3]);
        auto first=std::make_shared<phyworks::Solid>(std::move(pieces.first));
        auto second=std::make_shared<phyworks::Solid>(std::move(pieces.second));
        jlongArray result=env->NewLongArray(2);
        if(!result)return nullptr;
        jlong handles[2];
        {std::lock_guard<std::mutex> lock(mutex);
            if(next_solid<=0||next_solid>std::numeric_limits<jlong>::max()-2||solids.size()>4094)
                throw std::runtime_error("Solid handle budget reached");
            handles[0]=next_solid++;handles[1]=next_solid++;
            solids.emplace(handles[0],std::move(first));solids.emplace(handles[1],std::move(second));}
        env->SetLongArrayRegion(result,0,2,handles);
        return result;
    }catch(const std::invalid_argument& e){failure(env,"java/lang/IllegalArgumentException",e.what());}
    catch(const std::exception& e){failure(env,"java/lang/IllegalStateException",e.what());}
    return nullptr;
}
JNIEXPORT void JNICALL Java_cn_minerealms_phyworks_geometry_NativeGeometry_destroySolid(JNIEnv*,jclass,jlong handle) {
    std::lock_guard<std::mutex> lock(mutex);solids.erase(handle);
}
}
